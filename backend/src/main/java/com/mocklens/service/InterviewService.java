package com.mocklens.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mocklens.common.ApiException;
import com.mocklens.domain.SessionEntity;
import com.mocklens.domain.TurnEntity;
import com.mocklens.dto.AnswerRequest;
import com.mocklens.dto.StartRequest;
import com.mocklens.engine.Analysis;
import com.mocklens.engine.ScoringEngine;
import com.mocklens.kb.Kb;
import com.mocklens.kb.KnowledgeBaseService;
import com.mocklens.llm.LlmInterviewer;
import com.mocklens.repo.SessionRepository;
import com.mocklens.repo.TurnRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

/**
 * 面试流程编排：选题 → 逐轮作答与追问 → 结算 → 报告。
 * 状态（当前题号 / 追问轮次）存在会话表，因此刷新页面或换设备都能接着答。
 */
@Service
public class InterviewService {

    private static final String[] LEVELS = {"basic", "standard", "pressure"};

    private final KnowledgeBaseService kb;
    private final ScoringEngine engine;
    private final LlmInterviewer interviewer;
    private final SessionRepository sessions;
    private final TurnRepository turns;
    private final ObjectMapper mapper;
    // v2.4：下一场计划与面试官线漏洞档案打通
    private final com.mocklens.repo.LoopholeRepository loopholes;
    private final Random random = new Random();

    public InterviewService(KnowledgeBaseService kb, ScoringEngine engine, LlmInterviewer interviewer,
                            SessionRepository sessions, TurnRepository turns, ObjectMapper mapper,
                            com.mocklens.repo.LoopholeRepository loopholes) {
        this.kb = kb;
        this.engine = engine;
        this.interviewer = interviewer;
        this.sessions = sessions;
        this.turns = turns;
        this.mapper = mapper;
        this.loopholes = loopholes;
    }

    /* ============================================================
       开始
       ============================================================ */
    @Transactional
    public Map<String, Object> start(StartRequest req, String ownerId) {
        Kb.Position pos = kb.position(req.positionId())
                .orElseThrow(() -> ApiException.badRequest("未知岗位：" + req.positionId()));
        String bizLine = req.bizLineOrDefault();
        if (!kb.allows(bizLine, pos.id())) {
            throw ApiException.badRequest("岗位「" + pos.name() + "」不属于该业务线");
        }
        String level = req.levelOrDefault();
        if (!List.of(LEVELS).contains(level)) throw ApiException.badRequest("未知强度：" + level);

        List<Kb.Question> picked = (req.questionIds() != null && !req.questionIds().isEmpty())
                ? pickByIds(pos.id(), req.questionIds())
                : pick(pos.id(), req.countOrDefault(), level);
        if (picked.isEmpty()) throw ApiException.badRequest("该岗位暂无可用题目");

        SessionEntity s = new SessionEntity();
        // 96 位随机熵：同一毫秒并发开局也不会撞 sessionId（它还兼职换问法的种子）
        s.setId("s" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        s.setOwnerId(ownerId);
        s.setPositionId(pos.id());
        s.setLevel(level);
        s.setMode(req.modeOrDefault());
        s.setBizLine(bizLine);
        s.setSource(req.sourceOrDefault());
        s.setQuestionCount(picked.size());
        s.setQuestionIds(String.join(",", picked.stream().map(Kb.Question::id).toList()));
        s.setStartedAt(System.currentTimeMillis());
        s.setStatus("RUNNING");
        s.setCursor(0);
        s.setRound(0);
        sessions.save(s);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sessionId", s.getId());
        out.put("position", positionView(pos));
        out.put("level", level);
        out.put("mode", s.getMode());
        out.put("bizLine", s.getBizLine());
        out.put("source", s.getSource());
        out.put("questionCount", picked.size());
        out.put("startedAt", s.getStartedAt());
        out.put("questions", picked.stream().map(q -> questionBrief(q, s.getId())).toList());
        out.put("greeting", greeting(pos, picked.size(), level));
        return out;
    }

    private String greeting(Kb.Position pos, int n, String level) {
        String base = "你好，我是" + pos.name() + "这个岗位的面试官。今天大概 " + n
                + " 道题，会有追问，你可以想清楚再答。";
        return base + ("pressure".equals(level)
                ? "我说话会直一些，重点是帮你在真面试前被问住一次。"
                : "不用紧张，答不上来也没关系，我们可以换个角度。");
    }

    /* ============================================================
       作答
       ============================================================ */
    @Transactional
    public Map<String, Object> answer(String sessionId, AnswerRequest req, String ownerId) {
        SessionEntity s = load(sessionId, ownerId);
        if (!"RUNNING".equals(s.getStatus())) throw ApiException.conflict("本场面试已结束");

        List<String> qids = qids(s);
        if (s.getCursor() >= qids.size()) throw ApiException.conflict("本场题目已全部作答");

        String currentQid = qids.get(s.getCursor());
        if (req.questionId() != null && !req.questionId().isBlank() && !req.questionId().equals(currentQid)) {
            throw ApiException.conflict("题目进度不一致，请刷新后重试");
        }
        Kb.Question q = kb.question(currentQid)
                .orElseThrow(() -> ApiException.notFound("题目不存在：" + currentQid));
        Kb.Position pos = kb.position(s.getPositionId())
                .orElseThrow(() -> ApiException.notFound("岗位不存在"));

        boolean skip = req.skipped();
        String text = skip ? "" : (req.text() == null ? "" : req.text().trim());
        if (!skip && text.isEmpty()) throw ApiException.badRequest("回答不能为空");

        int round = s.getRound();
        Analysis a = engine.analyze(text, q, pos, skip ? null : req.rate());

        TurnEntity t = new TurnEntity();
        t.setSessionId(s.getId());
        t.setQid(q.id());
        t.setRound(round);
        // 追问轮的题干就是上一轮发出的追问，落库后刷新页面才能原样回放
        // 同一道题按场次稳定换一种问法：刷新页面不变，换一场换说法
        String asked = (round > 0 && s.getPendingFollowUp() != null)
                ? s.getPendingFollowUp() : q.askFor(s.getId());
        t.setQuestionText(asked);
        t.setAnswerText(text);
        t.setDurationMs(req.durationMs() == null ? 0 : req.durationMs());
        t.setAnalysisJson(json(a));
        t.setCreatedAt(System.currentTimeMillis());
        turns.save(t);

        List<TurnEntity> allTurns = turns.findBySessionIdOrderByIdAsc(s.getId());
        int seq = allTurns.size();

        String type = skip ? null : engine.decide(a, round, s.getPendingFollowType());
        // 压力强度对中低覆盖回答强制追问一轮；高分回答（引擎已判提前换题）不追加
        if (!skip && "pressure".equals(s.getLevel()) && round < 2 && a.cov() >= 0.25 && a.cov() < 0.7 && type == null) {
            type = "deep";
        }

        // 话术交给模型：追不追问由规则定，怎么开口由模型写。
        // 模型不可用/超时/格式不对就退回规则话术，面试流程不中断。
        String say;
        String fuText = null;
        boolean aiSaid = false;
        boolean inSpeech = false;
        if (skip) {
            say = "没关系，这题先跳过。";
        } else {
            Optional<LlmInterviewer.Talk> talk = interviewer.talk(new LlmInterviewer.Ctx(
                    // 题干始终给原题：追问轮再拿追问当题目，模型会以为在重复问同一句
                    pos.name(), s.getLevel(), q.askFor(s.getId()), text,
                    a.hitTags(), a.missTags(), round, type,
                    round > 0 ? s.getPendingFollowUp() : null,
                    // 前面几轮聊过什么。不给这段，模型每轮都在对同一条回答做孤立点评
                    recentHistory(allTurns),
                    // 岗位化追问：注入该岗位的追问风格与本场最看重的能力维度
                    posFocus(pos), topDimName(pos)));
            aiSaid = talk.isPresent();
            say = talk.map(LlmInterviewer.Talk::say).orElseGet(() -> engine.react(a, seq));
            if (type != null) {
                // 模型把追问写进了整段话里，就摘出来落库；摘不到（或模型没说话）才用模板补
                fuText = talk.map(x -> LlmInterviewer.lastQuestion(x.say())).orElse("");
                inSpeech = fuText != null && !fuText.isBlank() && say.contains(fuText);
                if (fuText == null || fuText.isBlank()) {
                    // 规则话术也按岗位风格差异化：模型不可用/没摘到追问时仍能体现岗位差异
                    fuText = engine.followUpText(q, type, a, text, pos);
                }
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("analysis", analysisBrief(a));
        out.put("reaction", say);
        out.put("ai", aiSaid);

        if (type != null) {
            s.setRound(round + 1);
            s.setPendingFollowUp(fuText);
            s.setPendingFollowType(type);
            sessions.save(s);
            Map<String, Object> fu = new LinkedHashMap<>();
            fu.put("type", type);
            fu.put("round", round + 1);
            fu.put("text", fuText);
            // true 表示这句话已经包含在上面的 reaction 里了，前端别再单独说一遍
            fu.put("inSpeech", inSpeech);
            out.put("finished", false);
            out.put("followUp", fu);
            out.put("questionIndex", s.getCursor());
            return out;
        }

        s.setCursor(s.getCursor() + 1);
        s.setRound(0);
        s.setPendingFollowUp(null);
        s.setPendingFollowType(null);
        if (s.getCursor() >= qids.size()) {
            Map<String, Object> report = buildReport(s, pos);
            out.put("finished", true);
            out.put("reportId", s.getId());
            out.put("report", report);
            return out;
        }
        sessions.save(s);
        Kb.Question next = kb.question(qids.get(s.getCursor()))
                .orElseThrow(() -> ApiException.notFound("题目不存在"));
        out.put("finished", false);
        out.put("followUp", null);
        out.put("questionIndex", s.getCursor());
        out.put("nextQuestion", questionBrief(next, s.getId()));
        return out;
    }

    /* ============================================================
       结算与报告
       ============================================================ */
    @Transactional
    public Map<String, Object> finish(String sessionId, String ownerId) {
        SessionEntity s = load(sessionId, ownerId);
        if ("FINISHED".equals(s.getStatus())) return report(sessionId, ownerId);
        if (turns.findBySessionIdOrderByIdAsc(sessionId).isEmpty()) {
            throw ApiException.badRequest("本场还没有任何作答，无法生成报告");
        }
        Kb.Position pos = kb.position(s.getPositionId()).orElseThrow(() -> ApiException.notFound("岗位不存在"));
        return buildReport(s, pos);
    }

    @Transactional
    public Map<String, Object> report(String sessionId, String ownerId) {
        SessionEntity s = load(sessionId, ownerId);
        if (s.getReportJson() == null || s.getReportJson().isBlank()) {
            if (turns.findBySessionIdOrderByIdAsc(sessionId).isEmpty()) {
                throw ApiException.conflict("本场尚未生成报告");
            }
            Kb.Position pos = kb.position(s.getPositionId()).orElseThrow(() -> ApiException.notFound("岗位不存在"));
            return buildReport(s, pos);
        }
        return parseMap(s.getReportJson());
    }

    private record Parsed(TurnEntity turn, Analysis a) {}

    private record Group(String qid, Kb.Question q, List<Parsed> turns, Analysis best,
                         List<String> hits, List<String> missing) {}

    private Map<String, Object> buildReport(SessionEntity s, Kb.Position pos) {
        List<TurnEntity> list = turns.findBySessionIdOrderByIdAsc(s.getId());
        List<Parsed> parsed = new ArrayList<>();
        for (TurnEntity t : list) {
            parsed.add(new Parsed(t, parseAnalysis(t.getAnalysisJson())));
        }

        Map<String, List<Parsed>> byQ = new LinkedHashMap<>();
        for (String qid : qids(s)) byQ.put(qid, new ArrayList<>());
        for (Parsed p : parsed) byQ.computeIfAbsent(p.turn().getQid(), k -> new ArrayList<>()).add(p);

        List<Group> groups = new ArrayList<>();
        for (Map.Entry<String, List<Parsed>> e : byQ.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            List<Parsed> g = e.getValue();
            Parsed best = g.get(0);
            for (Parsed p : g) if (p.a().cov() > best.a().cov()) best = p;
            Set<String> hits = new LinkedHashSet<>();
            for (Parsed p : g) hits.addAll(p.a().hitTags());
            Kb.Question q = kb.question(e.getKey()).orElse(null);
            groups.add(new Group(e.getKey(), q, g, best.a(), new ArrayList<>(hits), best.a().missTags()));
        }

        int techQs = 0;
        double techSum = 0, depthSum = 0, logicSum = 0, exprSum = 0, matchSum = 0;
        for (Group g : groups) {
            // 行为面与开放讨论没有标准考点，不参与「专业准确度」的统计
            if (g.q() != null && !"behavior".equals(g.q().cat()) && !"discuss".equals(g.q().cat())) {
                techQs++;
                techSum += g.best().cov() * 100;
            }
            depthSum += g.best().depth();
            logicSum += g.best().logic();
            exprSum += g.best().expr();
            matchSum += g.best().match();
        }
        int n = Math.max(1, groups.size());

        int fu = 0, fuGood = 0;
        for (Group g : groups) {
            if (g.turns().size() < 2) continue;
            fu++;
            double first = g.turns().get(0).a().cov();
            double last = g.turns().get(g.turns().size() - 1).a().cov();
            boolean added = g.turns().subList(1, g.turns().size()).stream().allMatch(p -> p.a().len() > 35);
            if (last > first + 0.08 || (added && last >= first)) fuGood++;
        }
        int comm = fu == 0 ? 62 : (int) Math.round(Math.min(100, 55 + ((double) fuGood / fu) * 45));

        Map<String, Integer> dims = new LinkedHashMap<>();
        dims.put("tech", (int) Math.round(Math.min(100, techQs == 0 ? 0 : techSum / techQs)));
        dims.put("depth", (int) Math.round(depthSum / n));
        dims.put("logic", (int) Math.round(logicSum / n));
        dims.put("expr", (int) Math.round(exprSum / n));
        dims.put("comm", comm);
        dims.put("match", (int) Math.round(matchSum / n));

        double totalRaw = 0;
        for (Map.Entry<String, Integer> e : dims.entrySet()) {
            totalRaw += e.getValue() * pos.weight().getOrDefault(e.getKey(), 0.0);
        }
        int total = (int) Math.round(totalRaw);
        String grade = total >= 85 ? "S" : total >= 76 ? "A" : total >= 66 ? "B" : total >= 55 ? "C" : "D";

        List<Group> byCov = new ArrayList<>(groups);
        byCov.sort(Comparator.comparingDouble((Group g) -> g.best().cov()).reversed());

        List<Map<String, Object>> highlights = new ArrayList<>();
        for (Group g : byCov) {
            if (g.best().cov() < 0.5 || highlights.size() >= 3) continue;
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("qid", g.qid());
            h.put("q", g.q() == null ? "" : g.q().q());
            h.put("quote", g.best().quote());
            h.put("cov", Math.round(g.best().cov() * 100));
            h.put("hits", g.hits());
            highlights.add(h);
        }

        List<Map<String, Object>> weak = new ArrayList<>();
        List<Group> asc = new ArrayList<>(byCov);
        Collections.reverse(asc);
        for (Group g : asc) {
            if (g.best().cov() >= 0.7 || weak.size() >= 3) continue;
            Map<String, Object> w = new LinkedHashMap<>();
            w.put("qid", g.qid());
            w.put("q", g.q() == null ? "" : g.q().q());
            w.put("cov", Math.round(g.best().cov() * 100));
            w.put("missing", g.missing());
            w.put("ref", g.q() == null ? "" : g.q().ref());
            w.put("cat", g.q() == null ? "" : g.q().cat());
            weak.add(w);
        }

        List<Map<String, Object>> dimRank = new ArrayList<>();
        for (Kb.Dim d : kb.dims()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", d.key());
            m.put("name", d.name());
            m.put("en", d.en());
            m.put("desc", d.desc());
            m.put("v", dims.getOrDefault(d.key(), 0));
            dimRank.add(m);
        }
        dimRank.sort(Comparator.comparingInt(m -> (int) m.get("v")));

        List<Map<String, Object>> evidence = new ArrayList<>();
        for (Group g : groups) {
            Kb.Question q = g.q();
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("qid", g.qid());
            e.put("q", q == null ? "" : q.q());
            e.put("cat", q == null ? "tech" : q.cat());
            e.put("rounds", g.turns().size());
            e.put("cov", Math.round(g.best().cov() * 100));
            e.put("hits", g.hits());
            e.put("missing", g.missing());
            e.put("hitN", g.hits().size());
            e.put("allN", q == null || q.points() == null ? 0 : q.points().size());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("tech", g.best().tech());
            m.put("depth", g.best().depth());
            m.put("logic", g.best().logic());
            m.put("expr", g.best().expr());
            m.put("match", g.best().match());
            e.put("m", m);
            Map<String, Object> k = new LinkedHashMap<>();
            k.put("mech", g.best().mech());
            k.put("bound", g.best().bound());
            k.put("con", g.best().contrast());
            k.put("nums", g.best().nums());
            k.put("struct", g.best().struct());
            k.put("filler", g.best().filler());
            k.put("avgSent", g.best().avgSent());
            k.put("jdHit", g.best().jdHit());
            e.put("k", k);
            e.put("quote", g.best().quote());
            e.put("len", g.best().len());
            evidence.add(e);
        }

        Map<String, Object> rep = new LinkedHashMap<>();
        rep.put("pos", s.getPositionId());
        rep.put("posName", pos.name());
        rep.put("level", s.getLevel());
        rep.put("mode", s.getMode());
        rep.put("startedAt", s.getStartedAt());
        rep.put("endedAt", System.currentTimeMillis());
        rep.put("qCount", groups.size());
        rep.put("turnCount", parsed.size());
        rep.put("dims", dims);
        rep.put("total", total);
        rep.put("grade", grade);
        rep.put("highlights", highlights);
        rep.put("weak", weak);
        rep.put("dimRank", dimRank);
        rep.put("evidence", evidence);
        rep.put("plan", buildPlan(dimRank, weak, pos));
        // v2.4 口径打通：下一场计划引用面试官线的未修复漏洞，提示去专项盘问
        try {
            List<com.mocklens.domain.LoopholeEntity> open = loopholes
                    .findByOwnerIdOrderByFoundAtDesc(s.getOwnerId())
                    .stream().filter(lp -> !lp.isResolved() && lp.getProbedCount() < 2)
                    .limit(2).toList();
            if (!open.isEmpty()) {
                List<String> tags = open.stream().map(com.mocklens.domain.LoopholeEntity::getTag).toList();
                Map<String, Object> drill = new LinkedHashMap<>();
                drill.put("tags", tags);
                drill.put("note", "面试官线漏洞档案里还有 " + open.size() + " 个未修复考点（"
                        + String.join("、", tags) + "）——去面试官模式对它们做一场专项盘问，问出来了会自动推进修复。");
                ((Map<String, Object>) rep.get("plan")).put("drill", drill);
            }
        } catch (Exception ignored) {
            /* 漏洞档案缺失不影响报告主链路 */
        }

        s.setStatus("FINISHED");
        s.setEndedAt((Long) rep.get("endedAt"));
        s.setTotal(total);
        s.setGrade(grade);
        s.setDimsJson(json(dims));
        s.setReportJson(json(rep));
        sessions.save(s);
        return rep;
    }

    /* ---------------- 七天计划 ---------------- */
    private static final Map<String, String[]> DIM_TASK = Map.of(
            "tech", new String[]{"补考点", "把本场失分题的「核心考点」逐条抄成卡片，合上答案口述一遍，再对照缺项。"},
            "depth", new String[]{"加一层", "每个回答强制加一句「边界/代价」：什么情况下不成立、代价是什么。"},
            "logic", new String[]{"改结构", "全部回答改用「结论 → 三点 → 收口」，先写 3 个关键词再开口。"},
            "expr", new String[]{"控节奏", "录音三遍，控制在 200 字/分，砍掉「那个/就是说」，每句不超过 40 字。"},
            "comm", new String[]{"接追问", "找同伴扮演追问者，每题被追问两次，训练「补充新信息」而不是重复原话。"},
            "match", new String[]{"换语言", "把口语化表述替换为岗位术语：后端说池化/幂等/JVM，前端说 LCP/合成层/分包。"}
    );

    private Map<String, Object> buildPlan(List<Map<String, Object>> dimRank,
                                           List<Map<String, Object>> weak, Kb.Position pos) {
        Map<String, Object> d1 = dimRank.get(0);
        Map<String, Object> d2 = dimRank.size() > 1 ? dimRank.get(1) : d1;
        String[] t1 = DIM_TASK.get((String) d1.get("key"));
        String[] t2 = DIM_TASK.get((String) d2.get("key"));

        List<Map<String, Object>> refs = new ArrayList<>();
        List<String> titles = new ArrayList<>();
        for (Map<String, Object> w : weak) {
            Optional<Kb.Unit> u = kb.unit((String) w.get("ref"));
            u.ifPresent(unit -> {
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("id", unit.id());
                r.put("title", unit.title());
                r.put("pos", unit.pos());
                refs.add(r);
                titles.add(unit.title());
            });
        }

        List<Map<String, Object>> days = new ArrayList<>();
        days.add(day("D1", "复盘：" + d1.get("name") + "专项（" + t1[0] + "）", t1[1]));
        days.add(day("D2", titles.size() > 0 ? "重做「" + titles.get(0) + "」类题" : "重做本场最低分题",
                "先看知识库的优秀回答骨架，合上后自己讲一遍并录音。"));
        days.add(day("D3", "复盘：" + d2.get("name") + "专项（" + t2[0] + "）", t2[1]));
        days.add(day("D4", titles.size() > 1 ? "重做「" + titles.get(1) + "」类题" : "换岗位视角重做两题",
                "用同一题对比岗位评估口径的差异，理解「岗位化」在哪里体现。"));
        days.add(day("D5", "交叉练习：同一题的三种问法", "原题 → 追问一 → 追问二，连做三遍，练接追问不断线。"));
        days.add(day("D6", "全真模考", "同一岗位、同一难度，完整跑一场，对比本场报告的分差。"));
        days.add(day("D7", "输出：把答案写成稿", "选 5 道高频题写成 150 字提纲，形成自己的「答案资产库」。"));

        Map<String, Object> plan = new LinkedHashMap<>();
        plan.put("focus", List.of(d1.get("name"), d2.get("name")));
        plan.put("days", days);
        plan.put("refs", refs);
        return plan;
    }

    private Map<String, Object> day(String d, String t, String s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("d", d);
        m.put("t", t);
        m.put("s", s);
        return m;
    }

    /* ============================================================
       历史
       ============================================================ */
    /**
     * 档案列表：真分页（JPA Pageable）。
     * 分页只切列表，成长曲线另外取最近 12 条，翻页时曲线不会跟着变。
     */
    @Transactional(readOnly = true)
    public Map<String, Object> history(int page, int size, String ownerId) {
        int p = Math.max(0, page);
        int s = Math.max(1, Math.min(50, size));
        Page<SessionEntity> result = sessions.findByOwnerIdAndStatus(
                ownerId, "FINISHED",
                PageRequest.of(p, s, Sort.by(Sort.Direction.DESC, "startedAt")));

        List<Map<String, Object>> items = new ArrayList<>();
        for (SessionEntity x : result.getContent()) items.add(historyRow(x));

        // 全量（倒序）：曲线取最近 12 场，统计用全部
        List<SessionEntity> all = sessions
                .findByOwnerIdAndStatusOrderByStartedAtDesc(ownerId, "FINISHED");

        List<Map<String, Object>> trend = new ArrayList<>();
        for (SessionEntity x : all) {
            if (trend.size() >= 12) break;
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("endedAt", x.getEndedAt() == null ? x.getStartedAt() : x.getEndedAt());
            t.put("total", x.getTotal());
            t.put("pos", x.getPositionId());
            trend.add(t);
        }
        Collections.reverse(trend);   // 曲线从左到右按时间正序

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        out.put("total", result.getTotalElements());
        out.put("page", result.getNumber());
        out.put("size", result.getSize());
        out.put("pages", result.getTotalPages());
        out.put("trend", trend);
        out.put("agg", aggregate(all));
        return out;
    }

    /** 统计：最高分与各维均值都基于全部已完成记录，不受翻页影响。 */
    private Map<String, Object> aggregate(List<SessionEntity> all) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (all.isEmpty()) {
            m.put("count", 0);
            m.put("best", 0);
            m.put("avgTotal", 0);
            m.put("avgDims", Map.of());
            return m;
        }
        int best = 0;
        int sum = 0;
        Map<String, Integer> dimSum = new LinkedHashMap<>();
        Map<String, Integer> dimCnt = new LinkedHashMap<>();
        for (SessionEntity s : all) {
            best = Math.max(best, s.getTotal());
            sum += s.getTotal();
            if (s.getDimsJson() == null) continue;
            for (Map.Entry<String, Object> e : parseMap(s.getDimsJson()).entrySet()) {
                if (!(e.getValue() instanceof Number n)) continue;
                dimSum.merge(e.getKey(), n.intValue(), Integer::sum);
                dimCnt.merge(e.getKey(), 1, Integer::sum);
            }
        }
        Map<String, Object> avgDims = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : dimSum.entrySet()) {
            int c = dimCnt.getOrDefault(e.getKey(), 1);
            avgDims.put(e.getKey(), Math.round(e.getValue() * 1f / c));
        }
        m.put("count", all.size());
        m.put("best", best);
        m.put("avgTotal", Math.round(sum * 1f / all.size()));
        m.put("avgDims", avgDims);
        return m;
    }

    private Map<String, Object> historyRow(SessionEntity s) {
        Kb.Position pos = kb.position(s.getPositionId()).orElse(null);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.getId());
        m.put("pos", s.getPositionId());
        m.put("posName", pos == null ? s.getPositionId() : pos.name());
        m.put("level", s.getLevel());
        m.put("mode", s.getMode());
        m.put("startedAt", s.getStartedAt());
        m.put("endedAt", s.getEndedAt() == null ? s.getStartedAt() : s.getEndedAt());
        m.put("total", s.getTotal());
        m.put("grade", s.getGrade());
        m.put("dims", s.getDimsJson() == null ? Map.of() : parseMap(s.getDimsJson()));
        m.put("qCount", s.getQuestionCount());
        return m;
    }

    @Transactional
    public void delete(String sessionId, String ownerId) {
        load(sessionId, ownerId);
        turns.deleteBySessionId(sessionId);
        sessions.deleteById(sessionId);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> session(String sessionId, String ownerId) {
        SessionEntity s = load(sessionId, ownerId);
        Kb.Position pos = kb.position(s.getPositionId()).orElse(null);
        List<String> qids = qids(s);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sessionId", s.getId());
        m.put("position", pos == null ? null : positionView(pos));
        m.put("level", s.getLevel());
        m.put("mode", s.getMode());
        m.put("bizLine", s.getBizLine() == null ? "personal" : s.getBizLine());
        m.put("source", s.getSource() == null ? "manual" : s.getSource());
        m.put("status", s.getStatus());
        m.put("cursor", s.getCursor());
        m.put("round", s.getRound());
        m.put("followUp", s.getPendingFollowUp());
        m.put("startedAt", s.getStartedAt());
        m.put("answered", turns.findBySessionIdOrderByIdAsc(sessionId).size());
        m.put("turns", turns.findBySessionIdOrderByIdAsc(sessionId).stream().map(this::turnView).toList());
        m.put("questions", qids.stream().map(id -> kb.question(id).map(q -> questionBrief(q, s.getId())).orElse(null))
                .filter(java.util.Objects::nonNull).toList());
        return m;
    }

    /* ============================================================
       工具
       ============================================================ */
    private SessionEntity load(String id, String ownerId) {
        SessionEntity s = sessions.findById(id)
                .orElseThrow(() -> ApiException.notFound("面试记录不存在：" + id));
        // 不属于本人的记录一律当作不存在，避免用 ID 探测别人的作答
        if (s.getOwnerId() != null && !s.getOwnerId().equals(ownerId)) {
            throw ApiException.notFound("面试记录不存在：" + id);
        }
        return s;
    }

    private List<String> qids(SessionEntity s) {
        if (s.getQuestionIds() == null || s.getQuestionIds().isBlank()) return List.of();
        return List.of(s.getQuestionIds().split(","));
    }

    /**
     * 题型顺序由知识库 cats 的 key 顺序决定，新增题型只需改 JSON，不用改代码。
     * 组卷按这个顺序轮转，保证「每种题型都抽到」，也让报告里的排序稳定。
     */
    private String[] catOrder() {
        List<String> keys = new ArrayList<>(kb.cats().keySet());
        return keys.isEmpty() ? new String[]{"tech"} : keys.toArray(new String[0]);
    }

    private List<Kb.Question> pick(String posId, int n, String level) {
        String[] CAT_ORDER = catOrder();
        List<Kb.Question> all = kb.questions(posId);
        List<Kb.Question> pool = all.stream().filter(q -> switch (level) {
            case "pressure" -> q.level() >= 2;
            case "basic" -> q.level() <= 2;
            default -> true;
        }).toList();

        Map<String, List<Kb.Question>> buckets = new LinkedHashMap<>();
        for (String c : CAT_ORDER) {
            List<Kb.Question> base = new ArrayList<>(all.stream().filter(q -> c.equals(q.cat())).toList());
            Collections.shuffle(base, random);
            List<Kb.Question> pref = new ArrayList<>(pool.stream().filter(q -> c.equals(q.cat())).toList());
            Collections.shuffle(pref, random);
            List<Kb.Question> merged = new ArrayList<>(pref);
            for (Kb.Question q : base) if (!merged.contains(q)) merged.add(q);
            buckets.put(c, merged);
        }

        List<Kb.Question> out = new ArrayList<>();
        int i = 0;
        while (out.size() < n && i < 80) {
            String c = CAT_ORDER[i % CAT_ORDER.length];
            List<Kb.Question> b = buckets.get(c);
            if (!b.isEmpty()) out.add(b.remove(0));
            i++;
        }
        out.sort(Comparator.comparingInt(q -> indexOf(CAT_ORDER, q.cat())));
        return out.size() > n ? out.subList(0, n) : out;
    }

    private static int indexOf(String[] arr, String v) {
        for (int i = 0; i < arr.length; i++) if (arr[i].equals(v)) return i;
        return arr.length;
    }

    /** 指定题目组卷：只接受属于该岗位的题号，去重、最多 10 题。 */
    private List<Kb.Question> pickByIds(String posId, List<String> ids) {
        List<Kb.Question> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String id : ids) {
            if (id == null || id.isBlank() || !seen.add(id)) continue;
            Kb.Question q = kb.question(id).orElse(null);
            if (q == null || !q.pos().equals(posId)) continue;
            out.add(q);
            if (out.size() >= 10) break;
        }
        return out;
    }

    /* ============================================================
       弱项专项训练：按上一场最低的两维抽取同类题
       ============================================================ */
    private static final Map<String, List<String>> DIM_CATS = Map.of(
            "tech", List.of("tech", "review"),
            "depth", List.of("tradeoff", "tech"),
            "logic", List.of("scene", "tradeoff"),
            "expr", List.of("behavior", "project"),
            "comm", List.of("trouble", "scene"),
            "match", List.of("project", "discuss")
    );

    @Transactional
    public Map<String, Object> retrain(String sessionId, int count, String ownerId) {
        SessionEntity s = load(sessionId, ownerId);
        Kb.Position pos = kb.position(s.getPositionId())
                .orElseThrow(() -> ApiException.notFound("岗位不存在"));
        Map<String, Object> rep = report(sessionId, ownerId);

        Map<String, Integer> dims = new LinkedHashMap<>();
        Object raw = rep.get("dims");
        if (raw instanceof Map<?, ?> m) {
            for (Map.Entry<?, ?> e : m.entrySet()) {
                dims.put(String.valueOf(e.getKey()), e.getValue() instanceof Number n ? n.intValue() : 0);
            }
        }
        List<Map.Entry<String, Integer>> ranked = new ArrayList<>(dims.entrySet());
        ranked.sort(Comparator.comparingInt(Map.Entry::getValue));
        String k1 = ranked.isEmpty() ? "tech" : ranked.get(0).getKey();
        String k2 = ranked.size() > 1 ? ranked.get(1).getKey() : k1;

        Map<String, String> names = new LinkedHashMap<>();
        for (Kb.Dim d : kb.dims()) names.put(d.key(), d.name());
        List<String> focus = List.of(names.getOrDefault(k1, k1), names.getOrDefault(k2, k2));

        Set<String> done = new LinkedHashSet<>(qids(s));
        Map<String, Kb.Question> picked = new LinkedHashMap<>();
        for (String key : List.of(k1, k2)) {
            for (String cat : DIM_CATS.getOrDefault(key, List.of("tech"))) {
                for (Kb.Question q : kb.questions(pos.id())) {
                    if (!cat.equals(q.cat()) || done.contains(q.id()) || picked.containsKey(q.id())) continue;
                    picked.put(q.id(), q);
                }
            }
        }
        // 不够就用同岗位其余题补，避免「练不了」
        if (picked.size() < count) {
            for (Kb.Question q : kb.questions(pos.id())) {
                if (picked.size() >= count) break;
                if (q.id() != null) picked.putIfAbsent(q.id(), q);
            }
        }
        List<String> ids = picked.values().stream().limit(Math.max(1, count)).map(Kb.Question::id).toList();
        if (ids.isEmpty()) throw ApiException.badRequest("同岗位暂无可练题目");

        Map<String, Object> out = start(new StartRequest(pos.id(), s.getLevel(), ids.size(), s.getMode(), ids,
                s.getBizLine(), "weak"), ownerId);
        out.put("focus", focus);
        out.put("fromSession", sessionId);
        out.put("reason", "上一场最低的两维是「" + focus.get(0) + "」和「" + focus.get(1)
                + "」，这组题按这两个维度对应的题型抽取，换一批问法再答一次。");
        out.put("greeting", out.get("greeting") + "这场我按你上一场最弱的两个维度挑了题："
                + focus.get(0) + "、" + focus.get(1) + "，重点看你这次能不能补上第二层。");
        return out;
    }

    /**
     * 岗位化追问的风格来源：优先用 caliber.comm（追问风格），
     * 拼上 caliber.depth（取舍要求）与 jd 前两项，让模型知道这个岗位"往哪压"。
     */
    private String posFocus(Kb.Position p) {
        if (p == null || p.caliber() == null) return null;
        StringBuilder sb = new StringBuilder();
        String comm = p.caliber().get("comm");
        String depth = p.caliber().get("depth");
        if (comm != null && !comm.isBlank()) sb.append(comm);
        if (depth != null && !depth.isBlank()) sb.append(' ').append(depth);
        if (p.jd() != null && !p.jd().isEmpty()) {
            sb.append(" 本岗位核心考点：")
              .append(String.join("、", p.jd().subList(0, Math.min(3, p.jd().size()))));
        }
        return sb.toString().isBlank() ? null : sb.toString();
    }

    /** 权重最高的维度名，作为模型追问时的隐性倾向，不直接念出来。 */
    private String topDimName(Kb.Position p) {
        if (p == null || p.weight() == null || p.weight().isEmpty()) return null;
        String top = p.weight().entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey).orElse(null);
        if (top == null) return null;
        return switch (top) {
            case "tech" -> "专业准确度";
            case "depth" -> "思考深度";
            case "logic" -> "逻辑严谨性";
            case "expr" -> "表达清晰度";
            case "comm" -> "沟通应变";
            case "match" -> "岗位匹配度";
            default -> top;
        };
    }

    private Map<String, Object> positionView(Kb.Position p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.id());
        m.put("name", p.name());
        m.put("short", p.shortName());
        m.put("tag", p.tag());
        m.put("color", p.color());
        m.put("salary", p.salary());
        m.put("intro", p.intro());
        m.put("weight", p.weight());
        m.put("jd", p.jd());
        m.put("caliber", p.caliber());
        return m;
    }

    /** 历史轮次：刷新面试间时用来回放对话，避免作答记录只剩在报告里。 */
    private Map<String, Object> turnView(TurnEntity t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("qid", t.getQid());
        m.put("round", t.getRound());
        m.put("q", t.getQuestionText());
        m.put("answer", t.getAnswerText());
        m.put("ms", t.getDurationMs());
        m.put("at", t.getCreatedAt());
        return m;
    }

    private Map<String, Object> questionBrief(Kb.Question q, String seed) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", q.id());
        m.put("cat", q.cat());
        m.put("level", q.level());
        m.put("ref", q.ref());
        // 本场抽中的问法（前端直接渲染这一条）
        m.put("q", q.askFor(seed));
        // 原题干 + 全部换问法，题库里可以逐条切换
        m.put("asks", q.asks());
        m.put("pointCount", q.points() == null ? 0 : q.points().size());
        return m;
    }

    /**
     * 最近几轮的问与答，喂给模型当"聊到哪儿了"的底稿。
     * <p>
     * 少了这段，模型每轮只能看到"题目 + 这一条回答"，于是把同一条回答反复点评一遍，
     * 表现为「你讲的是X，和Y不是一回事」轮轮重复——这才是"死板"的真正来源。
     * 最后一个元素是刚落库的本轮，要排除掉。
     */
    private static List<String> recentHistory(List<TurnEntity> all) {
        List<String> out = new ArrayList<>();
        if (all == null || all.size() <= 1) return out;
        List<TurnEntity> prev = all.subList(0, all.size() - 1);
        int from = Math.max(0, prev.size() - 4);
        for (TurnEntity t : prev.subList(from, prev.size())) {
            String a = t.getAnswerText();
            String ans = (a == null || a.isBlank()) ? "（这题跳过了）" : clipText(a, 150);
            out.add("你问：" + clipText(t.getQuestionText(), 70) + " → 他答：" + ans);
        }
        return out;
    }

    private static String clipText(String s, int n) {
        if (s == null) return "";
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() <= n ? t : t.substring(0, n) + "…";
    }

    private Map<String, Object> analysisBrief(Analysis a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cov", Math.round(a.cov() * 100));
        m.put("tech", a.tech());
        m.put("depth", a.depth());
        m.put("logic", a.logic());
        m.put("expr", a.expr());
        m.put("match", a.match());
        m.put("hits", a.hitTags());
        m.put("missing", a.missTags());
        m.put("quote", a.quote());
        m.put("len", a.len());
        return m;
    }

    private String json(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (Exception e) {
            throw new IllegalStateException("JSON 序列化失败", e);
        }
    }

    private Analysis parseAnalysis(String json) {
        try {
            return mapper.readValue(json, Analysis.class);
        } catch (Exception e) {
            throw new IllegalStateException("作答分析结果解析失败", e);
        }
    }

    private Map<String, Object> parseMap(String json) {
        try {
            return mapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (Exception e) {
            throw new IllegalStateException("报告解析失败", e);
        }
    }

    /* ============================================================
       逐轮对话与导出（v1.9 新增）
       ============================================================ */

    /** 逐轮对话记录：按题目分组，每轮含问题、原话、用时与覆盖率，复盘可直接引用。 */
    @Transactional(readOnly = true)
    public Map<String, Object> transcript(String sessionId, String ownerId) {
        SessionEntity s = load(sessionId, ownerId);
        List<TurnEntity> list = turns.findBySessionIdOrderByIdAsc(sessionId);
        List<Map<String, Object>> items = new ArrayList<>();
        LinkedHashMap<String, Map<String, Object>> byQid = new LinkedHashMap<>();
        for (TurnEntity t : list) {
            Map<String, Object> g = byQid.computeIfAbsent(t.getQid(), k -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("qid", t.getQid());
                m.put("q", t.getQuestionText());
                m.put("rounds", new ArrayList<Map<String, Object>>());
                items.add(m);
                return m;
            });
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("round", t.getRound());
            r.put("question", t.getQuestionText());
            r.put("answer", t.getAnswerText() == null ? "" : t.getAnswerText());
            r.put("durationMs", t.getDurationMs());
            try {
                Map<String, Object> a = mapper.readValue(t.getAnalysisJson() == null ? "{}" : t.getAnalysisJson(),
                        new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
                r.put("cov", a.get("cov"));
                r.put("missing", a.get("missing"));
            } catch (Exception e) {
                r.put("cov", null);
            }
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> rounds = (List<Map<String, Object>>) g.get("rounds");
            rounds.add(r);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sessionId", sessionId);
        out.put("posName", kb.position(s.getPositionId()).map(Kb.Position::name).orElse(s.getPositionId()));
        out.put("status", s.getStatus());
        out.put("total", s.getTotal());
        out.put("questions", items);
        return out;
    }

    /** 审计卡导出：服务端生成可直接分享的 markdown 文本，与前端审计卡同口径。 */
    @Transactional(readOnly = true)
    public Map<String, Object> exportCard(String sessionId, String ownerId) {
        Map<String, Object> rep = report(sessionId, ownerId);
        StringBuilder sb = new StringBuilder();
        sb.append("【面鉴 MockLens · 评分审计卡】\n");
        sb.append(rep.get("posName")).append(" · ").append(rep.get("grade")).append(" 级 · 总分 ")
                .append(rep.get("total")).append("/100\n\n");
        sb.append("— 六维评分 —\n");
        Object dims = rep.get("dims");
        if (dims instanceof Map<?, ?> dm) {
            for (Map.Entry<?, ?> e : dm.entrySet()) sb.append(e.getKey()).append(": ").append(e.getValue()).append("\n");
        }
        sb.append("\n— 逐题核验 —\n");
        Object evd = rep.get("evidence");
        int i = 1;
        if (evd instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> e) {
                    sb.append("第").append(i++).append("题 覆盖率 ").append(e.get("cov")).append("%")
                            .append("｜缺失: ").append(e.get("missing")).append("\n");
                }
            }
        }
        sb.append("\n本卡每条分数都对应报告中的可下钻证据：命中词、缺失考点与用户原话，评分不是黑盒。");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("filename", "mocklens-audit-" + sessionId + ".md");
        out.put("text", sb.toString());
        out.put("generatedAt", System.currentTimeMillis());
        return out;
    }
}

