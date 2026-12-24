package com.mocklens.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mocklens.common.ApiException;
import com.mocklens.domain.LoopholeEntity;
import com.mocklens.domain.MistakeEntity;
import com.mocklens.domain.SessionEntity;
import com.mocklens.kb.Kb;
import com.mocklens.kb.KnowledgeBaseService;
import com.mocklens.repo.LoopholeRepository;
import com.mocklens.repo.MistakeRepository;
import com.mocklens.repo.SessionRepository;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 面试官视角模式：让用户当面试官，盘问一位「有缺陷的 AI 候选人」。
 *
 * 反向引擎：常规模式里这些 points 是评分依据（用户答没答到）；
 * 这里把同一套考点反过来——候选人开局只说出一小部分浅层要点，
 * 把其余考点「藏着」，用户必须通过追问（关键词命中）把它们挖出来。
 * 挖出多少、用什么问法挖，就是「提问质量分」的依据。
 *
 * v2.2 互证：开局注入用户自己的被面试历史（缺失考点 + 原话引用），
 * 盘问时提示「这题正问在你自己的漏洞上」，收卷时给出两角色对照报告——
 * 你历史报告里漏掉的考点，这次作为面试官问出了哪些；两个角色都漏掉的，
 * 就是需要重练的「真漏洞」。
 *
 * v2.3 漏洞生命周期闭环 + 追问链深度引擎：
 * - 真漏洞跨会话持久化（LoopholeEntity）：发现 → 盘问验证（probedCount）→
 *   修复判定（掌握度达标/连续两轮问出）自动推进，并沉淀进错题本生成下一场重练计划；
 * - 隐藏考点分浅层/深层两层：深层话题要先挖出浅层才会暴露（候选人本能回避），
 *   连续扑空时候选人逐级不耐烦，同一题追问两轮以上有链深度加成。
 *
 * 纯规则生成，不依赖 LLM：离线可演示、结果可复现、考点泄露完全可控。
 */
@Service
public class InterviewerService {

    private final KnowledgeBaseService kb;
    private final SessionRepository trainings;
    private final MistakeRepository mistakes;
    private final LoopholeRepository loopholes;
    private final MasteryService masteryService;
    private final ObjectMapper mapper;
    private final SecureRandom random = new SecureRandom();

    /** 面试官会话是训练场不是正式考试，存内存即可；绑定 ownerId 防串用。 */
    private final Map<String, IvSession> sessions = new ConcurrentHashMap<>();

    /** 会话数上限：超出后淘汰最早的，防内存膨胀。 */
    private static final int MAX_SESSIONS = 500;

    public InterviewerService(KnowledgeBaseService kb, SessionRepository trainings,
                              MistakeRepository mistakes, LoopholeRepository loopholes,
                              MasteryService masteryService, ObjectMapper mapper) {
        this.kb = kb;
        this.trainings = trainings;
        this.mistakes = mistakes;
        this.loopholes = loopholes;
        this.masteryService = masteryService;
        this.mapper = mapper;
    }

    /* ============================================================
       对外 API
       ============================================================ */

    /**
     * 开局：选 N 道题，每题生成一位只说了浅层考点的候选人。
     * focusTag 非空时进入「专项盘问」：只挑包含该考点的题，且该考点强制隐藏（浅层可挖）。
     */
    public Map<String, Object> start(String uid, String positionId, int qCount, String focusTag) {
        if (uid == null || uid.isBlank()) throw ApiException.unauthorized("请先登录");
        String ft = focusTag == null ? "" : focusTag.trim();
        List<Kb.Question> pool;
        if (ft.isEmpty()) {
            pool = pickPool(positionId, qCount);
        } else {
            List<Kb.Question> scoped = new ArrayList<>();
            if (positionId != null && !positionId.isBlank() && !"all".equals(positionId)) {
                scoped.addAll(kb.questions(positionId));
            } else {
                for (Kb.Position p : kb.positions()) scoped.addAll(kb.questions(p.id()));
            }
            pool = new ArrayList<>(scoped.stream()
                    .filter(q -> q.points() != null && q.points().stream().anyMatch(p -> ft.equals(p.tag())))
                    .toList());
            if (pool.isEmpty()) throw ApiException.badRequest("该考点暂无可盘问的题目，换个考点试试");
        }
        if (pool.isEmpty()) throw ApiException.badRequest("该岗位暂无题目，换个岗位试试");

        IvSession s = new IvSession();
        s.id = "iv" + Long.toString(System.currentTimeMillis(), 36) + Integer.toString(random.nextInt(1296), 36);
        s.ownerId = uid;
        s.posId = positionId == null || positionId.isBlank() ? "all" : positionId;
        Kb.Position pos = s.posId.equals("all") ? null : kb.position(s.posId).orElse(null);
        s.posName = pos == null ? "跨岗位" : pos.name();
        s.selfWeak = buildSelfWeak(uid);
        s.focusTag = ft;

        for (Kb.Question q : pool) s.questions.add(IvQuestion.open(q, random, ft));
        if (sessions.size() >= MAX_SESSIONS) {
            sessions.keySet().stream().findFirst().ifPresent(sessions::remove);
        }
        sessions.put(s.id, s);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sessionId", s.id);
        out.put("position", s.posName);
        out.put("questionCount", s.questions.size());
        out.put("qIndex", 0);
        if (ft.isEmpty()) {
            out.put("intro", "你现在是面试官。下面这位候选人只准备了一半——"
                    + "每个回答都藏着没说到的考点，用你的问题把它们挖出来。"
                    + "注意：深层要点要先把表层聊开才会暴露，别在第一问就问太深。");
        } else {
            out.put("intro", "专项盘问：这位候选人开场刻意回避了考点「" + ft + "」。"
                    + "把它挖出来，然后想一想——换成你答，能比他强多少。");
        }
        out.put("focusTag", ft.isEmpty() ? null : ft);
        out.put("question", s.cur().view());
        // 互证：带着自己的历史漏洞去盘问
        Map<String, Object> focus = new LinkedHashMap<>();
        focus.put("tags", s.selfWeak);
        focus.put("enough", !s.selfWeak.isEmpty());
        focus.put("hint", s.selfWeak.isEmpty()
                ? "你还没有常规面试的失分记录；先完成一场模拟面试，这里的盘问就能和你的报告互相印证。"
                : "这是你常规面试里反复失分的考点——带着它们去盘问，看看你能不能问出自己都答不好的东西。");
        out.put("selfFocus", focus);
        return out;
    }

    /** 用户（面试官）提问：命中隐藏考点的关键词就「逼」候选人说出来。 */
    public Map<String, Object> ask(String uid, String sessionId, String question) {
        IvSession s = own(uid, sessionId);
        IvQuestion q = s.cur();
        if (q == null) throw ApiException.badRequest("本场已完成，请调用 finish 查看提问质量报告");
        if (question == null || question.isBlank()) throw ApiException.badRequest("问题不能为空");

        IvQuestion.Round r = q.ask(question);
        s.turnCount++;

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("qIndex", s.qIndex);
        out.put("reply", r.reply);
        out.put("hitTags", r.hitTags);
        out.put("hitNew", r.hitTags.size());
        out.put("depth", r.depth);
        out.put("gated", r.gated);
        out.put("chain", r.chain);
        out.put("hiddenLeft", q.hiddenTags.size());
        out.put("deepLeft", q.hiddenTags.stream().mapToInt(t -> q.depth.getOrDefault(t, 1) == 2 ? 1 : 0).sum());
        out.put("quality", r.quality);
        out.put("tip", r.tip);
        out.put("finished", false);
        // 互证：本轮问到的考点若正是自己历史失分的，当场点破
        Set<String> weakTags = selfWeakTags(s);
        List<String> related = r.hitTags.stream().filter(weakTags::contains).toList();
        if (!related.isEmpty()) {
            out.put("selfCheck", Map.of(
                    "related", related,
                    "note", "这题正问在你自己上次失分的考点上（" + String.join("、", related)
                            + "）——你问得出来，说明你知道正确答案长什么样。"));
        }
        // 当前题的隐藏考点全被挖完，自动进入下一题
        if (q.hiddenTags.isEmpty()) {
            IvQuestion next = s.next();
            if (next != null) {
                out.put("nextQuestion", next.view());
                out.put("advanced", true);
            } else {
                out.put("advanced", false);
            }
        }
        return out;
    }

    /** 主动换下一题（当前题没挖完也允许，换题视为放弃剩余隐藏考点）。 */
    public Map<String, Object> next(String uid, String sessionId) {
        IvSession s = own(uid, sessionId);
        IvQuestion next = s.next();
        Map<String, Object> out = new LinkedHashMap<>();
        if (next == null) {
            out.put("finished", true);
            out.put("report", finish(uid, sessionId));
        } else {
            out.put("finished", false);
            out.put("qIndex", s.qIndex);
            out.put("question", next.view());
        }
        return out;
    }

    /** 收卷：按挖掘率、问法结构、追问链深度合成提问质量分与逐题复盘。 */
    public Map<String, Object> finish(String uid, String sessionId) {
        IvSession s = own(uid, sessionId);

        int hiddenTotal = 0;
        int uncoveredTotal = 0;
        int structRounds = 0;
        int repeatRounds = 0;
        int roundCount = 0;
        int deepDugTotal = 0;
        int multiTurnQ = 0;
        List<Map<String, Object>> perQ = new ArrayList<>();
        for (IvQuestion q : s.questions) {
            hiddenTotal += q.hiddenAtOpen;
            uncoveredTotal += q.hiddenTags.size();
            roundCount += q.rounds.size();
            structRounds += q.rounds.stream().filter(r -> r.structured).count();
            repeatRounds += q.rounds.stream().filter(r -> r.repeated).count();
            deepDugTotal += q.dugTags.stream().filter(t -> q.depth.getOrDefault(t, 1) == 2).count();
            int hitRounds = (int) q.rounds.stream().filter(r -> r.hitTags != null && !r.hitTags.isEmpty()).count();
            if (hitRounds >= 2) multiTurnQ++;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("q", q.qText);
            m.put("asked", q.rounds.size());
            m.put("hidden", q.hiddenAtOpen);
            m.put("dug", q.hiddenAtOpen - q.hiddenTags.size());
            m.put("missed", new ArrayList<>(q.hiddenTags));
            m.put("dugTags", new ArrayList<>(q.dugTags));
            m.put("deepDug", q.dugTags.stream().filter(t -> q.depth.getOrDefault(t, 1) == 2).count());
            m.put("multiTurn", hitRounds >= 2);
            perQ.add(m);
        }

        double digRate = hiddenTotal == 0 ? 0 : (double) (hiddenTotal - uncoveredTotal) / hiddenTotal;
        double structRate = roundCount == 0 ? 0 : (double) structRounds / roundCount;
        int repeatPenalty = Math.min(15, repeatRounds * 5);
        // 追问链加成：能对同一题连续两轮以上挖出要点的题，每题 +5，封顶 +10
        int chainBonus = Math.min(10, multiTurnQ * 5);
        int score = clamp((int) Math.round(45 + 40 * digRate + 15 * structRate) - repeatPenalty + chainBonus);
        String grade = score >= 90 ? "S" : score >= 78 ? "A" : score >= 62 ? "B" : score >= 45 ? "C" : "D";

        List<String> advice = new ArrayList<>();
        if (digRate < 0.5) advice.add("一半以上的隐藏考点没挖出来：别只问「是什么」，多问「为什么这么设计、边界在哪、代价是什么」。");
        if (structRate < 0.4) advice.add("问法偏随口：带上「对比一下 / 举个例子 / 数字化」这类结构词，候选人的回答质量会立刻显形。");
        if (repeatPenalty > 0) advice.add("有 " + repeatRounds + " 次和上一问几乎重复的问题——真实面试里连续重复会显得没听对方在说什么。");
        if (hiddenTotal > 0 && multiTurnQ == 0) advice.add("你只追了一层：候选人的第一句回答只是引子，真正的破绽在第二问、第三问里——盯住一个话题连续深挖，比每个话题都浅浅带过有效得多。");
        if (advice.isEmpty()) advice.add("追问的结构和深度都到位了：你已经具备真实面试官的盘问手感。");

        Map<String, Object> cross = crossReport(s);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> covered = (List<Map<String, Object>>) cross.get("covered");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> uncovered = (List<Map<String, Object>>) cross.get("uncovered");

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("score", score);
        out.put("grade", grade);
        out.put("digRate", Math.round(digRate * 100));
        out.put("structRate", Math.round(structRate * 100));
        out.put("rounds", roundCount);
        out.put("repeated", repeatRounds);
        out.put("chainBonus", chainBonus);
        out.put("deepDug", deepDugTotal);
        out.put("questions", perQ);
        out.put("advice", advice);
        out.put("posName", s.posName);
        out.put("cross", cross);
        // v2.3 漏洞生命周期：真漏洞持久化追踪 + 错题本沉淀 + 下一场重练计划
        Map<String, Object> life = persistLoopholes(uid, covered, uncovered, s.posId);
        out.put("nextPlan", buildNextPlan(uncovered, s.posId));
        out.put("seeded", life.get("seeded"));
        out.put("loopholeNote", life.get("note"));
        // v2.4 专项盘问：报告标注本场锁定考点，与漏洞板一一对应
        out.put("focusTag", s.focusTag.isEmpty() ? null : s.focusTag);
        return out;
    }

    /* ============================================================
       漏洞生命周期闭环（v2.3）：发现 → 盘问验证 → 修复判定
       ============================================================ */

    /**
     * 收卷时把互证结果写进漏洞档案与错题本：
     * - covered（这次问出来了）：probedCount+1——你其实知道答案长什么样；
     * - uncovered（两个角色都漏掉）：登记/累计「真漏洞」，并自动沉淀进错题本生成重练线索。
     */
    private Map<String, Object> persistLoopholes(String uid, List<Map<String, Object>> covered,
                                                 List<Map<String, Object>> uncovered, String posId) {
        long now = System.currentTimeMillis();
        for (Map<String, Object> w : covered) {
            String tag = String.valueOf(w.get("tag"));
            LoopholeEntity lp = loopholes.findByOwnerIdAndTag(uid, tag).orElseGet(() -> newLp(uid, w, now));
            lp.setProbedCount(lp.getProbedCount() + 1);
            lp.setLastProbedAt(now);
            loopholes.save(lp);
        }
        int seeded = 0;
        for (Map<String, Object> w : uncovered) {
            String tag = String.valueOf(w.get("tag"));
            LoopholeEntity lp = loopholes.findByOwnerIdAndTag(uid, tag).orElseGet(() -> newLp(uid, w, now));
            lp.setMissedCount(lp.getMissedCount() + 1);
            lp.setLastMissedAt(now);
            loopholes.save(lp);
            // 真漏洞自动沉淀进错题本：走原有「错题 → 专项练习 → 自动标记掌握」的闭环
            if (seedMistake(uid, w)) seeded++;
        }
        String note;
        if (uncovered.isEmpty()) {
            note = covered.isEmpty()
                    ? "还没有可互证的历史漏洞。"
                    : "本轮没有新真漏洞——历史弱项全部被你问出来了。";
        } else {
            note = seeded > 0
                    ? "已把 " + seeded + " 个真漏洞写入错题本，并生成下一场重练计划——按计划练完，这里的漏洞状态会自动推进。"
                    : "真漏洞都已在错题本里，保持按计划重练。";
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("seeded", seeded);
        out.put("note", note);
        return out;
    }

    private LoopholeEntity newLp(String uid, Map<String, Object> w, long now) {
        LoopholeEntity lp = new LoopholeEntity();
        lp.setOwnerId(uid);
        lp.setTag(String.valueOf(w.get("tag")));
        lp.setQid(w.get("qid") == null ? null : String.valueOf(w.get("qid")));
        lp.setQuestionText(w.get("q") == null ? "" : String.valueOf(w.get("q")));
        lp.setQuote(w.get("quote") == null ? "" : String.valueOf(w.get("quote")));
        lp.setPos(w.get("pos") == null ? null : String.valueOf(w.get("pos")));
        lp.setFoundAt(now);
        return lp;
    }

    /** 真漏洞写入错题本（按 学员+题目 合并，取并集；不覆盖已有掌握状态以外的数据）。 */
    private boolean seedMistake(String uid, Map<String, Object> w) {
        try {
            String tag = String.valueOf(w.get("tag"));
            Object qidObj = w.get("qid");
            String qid = qidObj == null ? "" : String.valueOf(qidObj);
            if (qid.isBlank() || "null".equals(qid)) return false;
            MistakeEntity m = mistakes.findByOwnerIdAndQid(uid, qid).orElseGet(() -> {
                MistakeEntity n = new MistakeEntity();
                n.setOwnerId(uid);
                n.setQid(qid);
                n.setQuestionText(String.valueOf(w.getOrDefault("q", "(题干缺失)")));
                n.setCreatedAt(System.currentTimeMillis());
                return n;
            });
            java.util.LinkedHashSet<String> merged = new java.util.LinkedHashSet<>();
            if (m.getMissingTags() != null) {
                for (String t : m.getMissingTags().split(",")) {
                    if (!t.isBlank()) merged.add(t.trim());
                }
            }
            boolean changed = merged.add(tag);
            m.setPos(w.get("pos") == null ? m.getPos() : String.valueOf(w.get("pos")));
            if (m.getQuestionText() == null || m.getQuestionText().isBlank()) {
                m.setQuestionText(String.valueOf(w.getOrDefault("q", "(题干缺失)")));
            }
            String qidF = qid;
            kb.question(qidF).ifPresent(qq -> m.setRef(qq.ref()));
            m.setMissingTags(String.join(",", merged));
            m.setMastered(false);
            m.setUpdatedAt(System.currentTimeMillis());
            mistakes.save(m);
            return changed;
        } catch (Exception e) {
            return false; // 沉淀失败不阻塞收卷
        }
    }

    /** 下一场重练计划：为每个真漏洞从题库挑一道含该考点的具体题。 */
    private List<Map<String, Object>> buildNextPlan(List<Map<String, Object>> uncovered, String posId) {
        List<Map<String, Object>> plan = new ArrayList<>();
        for (Map<String, Object> w : uncovered) {
            if (plan.size() >= 5) break;
            String tag = String.valueOf(w.get("tag"));
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("tag", tag);
            Kb.Question hit = findQuestionByTag(tag, posId);
            if (hit != null) {
                item.put("qid", hit.id());
                item.put("q", hit.q());
                item.put("pos", hit.pos());
                item.put("how", "下一场把这道题排进去；答题时刻意把「" + tag + "」讲透，错题本会自动给你销账。");
            } else {
                item.put("qid", w.get("qid"));
                item.put("q", w.get("q"));
                item.put("pos", w.get("pos"));
                item.put("how", "题库里暂无直接对应的题：去错题本按原题重练，答到「" + tag + "」即算补上。");
            }
            plan.add(item);
        }
        return plan;
    }

    private Kb.Question findQuestionByTag(String tag, String posId) {
        List<Kb.Question> scoped = new ArrayList<>();
        if (posId != null && !posId.isBlank() && !"all".equals(posId)) scoped.addAll(kb.questions(posId));
        if (scoped.isEmpty()) {
            for (Kb.Position p : kb.positions()) scoped.addAll(kb.questions(p.id()));
        }
        for (Kb.Question q : scoped) {
            if (q.points() != null && q.points().stream().anyMatch(pt -> tag.equals(pt.tag()))) return q;
        }
        if (posId != null && !"all".equals(posId)) {
            for (Kb.Position p : kb.positions()) {
                if (p.id().equals(posId)) continue;
                for (Kb.Question q : kb.questions(p.id())) {
                    if (q.points() != null && q.points().stream().anyMatch(pt -> tag.equals(pt.tag()))) return q;
                }
            }
        }
        return null;
    }

    /** 漏洞追踪板：跨会话聚合每个真漏洞的演化状态（发现 → 盘问验证 → 修复）。 */
    public Map<String, Object> loopholes(String uid) {
        if (uid == null || uid.isBlank()) throw ApiException.unauthorized("请先登录");
        Map<String, Integer> masteryMap = new LinkedHashMap<>();
        try {
            Map<String, Object> mst = masteryService.mastery(uid);
            if (mst.get("tags") instanceof List<?> rows) {
                for (Object o : rows) {
                    if (o instanceof Map<?, ?> r && r.get("tag") != null) {
                        masteryMap.put(String.valueOf(r.get("tag")), ((Number) r.get("mastery")).intValue());
                    }
                }
            }
        } catch (Exception ignored) {
            // 掌握度缺失时只影响修复判定，不影响列表
        }
        List<Map<String, Object>> items = new ArrayList<>();
        int fixedCount = 0;
        for (LoopholeEntity lp : loopholes.findByOwnerIdOrderByFoundAtDesc(uid)) {
            Integer m = masteryMap.get(lp.getTag());
            boolean fixed = lp.isResolved() || lp.getProbedCount() >= 2 || (m != null && m >= 60);
            if (fixed && !lp.isResolved()) {
                lp.setResolved(true);
                lp.setResolvedAt(System.currentTimeMillis());
                loopholes.save(lp);
            }
            String status = fixed ? "已修复" : lp.getProbedCount() > 0 ? "盘问验证中" : "待盘问验证";
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("tag", lp.getTag());
            it.put("q", lp.getQuestionText());
            it.put("quote", lp.getQuote());
            it.put("pos", lp.getPos());
            it.put("foundAt", lp.getFoundAt());
            it.put("probedCount", lp.getProbedCount());
            it.put("missedCount", lp.getMissedCount());
            it.put("mastery", m == null ? null : m);
            it.put("status", status);
            it.put("fixedVia", fixed ? (lp.getProbedCount() >= 2 && (m == null || m < 60) ? "连续两轮互证都能问出" : "掌握度达标") : null);
            items.add(it);
            if (fixed) fixedCount++;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        out.put("total", items.size());
        out.put("fixedCount", fixedCount);
        out.put("pendingCount", items.size() - fixedCount);
        out.put("hint", items.isEmpty()
                ? "还没有档案。先完成一场常规面试，再用面试官模式盘问一次，真漏洞会自动登记在这里。"
                : "「两个角色都漏掉」的考点登记于此：被你问出来会推进到「盘问验证中」，掌握度达标自动判「已修复」。");
        return out;
    }

    /* ============================================================
       互证：两种角色的训练结果互相印证（v2.2）
       ============================================================ */

    /** 收卷对照：历史报告缺失的考点，这次作为面试官问出了哪些。 */
    private Map<String, Object> crossReport(IvSession s) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("covered", new ArrayList<Map<String, Object>>());
        out.put("uncovered", new ArrayList<Map<String, Object>>());
        out.put("enough", !s.selfWeak.isEmpty());
        if (s.selfWeak.isEmpty()) {
            out.put("verdict", "先完成一场常规模拟面试，这里会把你的提问结果和被面试报告互相印证。");
            return out;
        }

        Set<String> dugAll = new HashSet<>();
        for (IvQuestion q : s.questions) dugAll.addAll(q.dugTags);

        List<Map<String, Object>> covered = new ArrayList<>();
        List<Map<String, Object>> uncovered = new ArrayList<>();
        for (Map<String, Object> w : s.selfWeak) {
            String tag = String.valueOf(w.get("tag"));
            (dugAll.contains(tag) ? covered : uncovered).add(w);
        }

        int total = s.selfWeak.size();
        int asked = covered.size();
        int blind = uncovered.size();
        StringBuilder v = new StringBuilder();
        v.append("你的历史报告里共缺失 ").append(total).append(" 个考点；这次作为面试官，你问出了其中 ")
                .append(asked).append(" 个");
        if (asked > 0) {
            v.append("——你其实知道正确答案长什么样，答题时别丢下就行");
        }
        v.append("。");
        if (blind > 0) {
            v.append("剩下 ").append(blind).append(" 个两个角色都没碰到，是「真漏洞」：")
                    .append("不仅答不上，连它该被问都没意识到——优先去错题本重练。");
        } else if (total > 0) {
            v.append("全部被你问到了，说明你对这些考点的敏感度已经建立起来。");
        }

        out.put("total", total);
        out.put("covered", covered);
        out.put("uncovered", uncovered);
        out.put("verdict", v.toString());
        return out;
    }

    /** 从用户常规面试的已固化报告里提取缺失考点与原话引用（原句证据），并携带来源题 qid/岗位。 */
    private List<Map<String, Object>> buildSelfWeak(String uid) {
        List<SessionEntity> list = trainings.findByOwnerIdAndStatusOrderByStartedAtDesc(uid, "FINISHED");
        Map<String, Map<String, Object>> byTag = new LinkedHashMap<>();
        for (SessionEntity se : list) {
            String json = se.getReportJson();
            if (json == null || json.isBlank()) continue;
            Map<String, Object> rep;
            try {
                rep = mapper.readValue(json, new TypeReference<Map<String, Object>>() { });
            } catch (Exception e) {
                continue;
            }
            if (!(rep.get("evidence") instanceof List<?> rows)) continue;
            for (Object o : rows) {
                if (!(o instanceof Map<?, ?> e)) continue;
                if (!(e.get("missing") instanceof List<?> tags)) continue;
                String q = e.get("q") == null ? "" : e.get("q").toString();
                String quote = e.get("quote") == null ? "" : e.get("quote").toString();
                String qid = e.get("qid") == null ? "" : e.get("qid").toString();
                for (Object t : tags) {
                    if (t == null) continue;
                    String tag = t.toString().trim();
                    if (tag.isEmpty() || tag.length() > 40) continue;
                    Map<String, Object> m = byTag.computeIfAbsent(tag, k -> {
                        Map<String, Object> nm = new LinkedHashMap<>();
                        nm.put("tag", k);
                        nm.put("count", 0);
                        nm.put("q", q);
                        nm.put("quote", quote);
                        nm.put("qid", qid);
                        nm.put("pos", se.getPositionId());
                        return nm;
                    });
                    m.put("count", (int) m.get("count") + 1);
                }
            }
        }
        List<Map<String, Object>> out = new ArrayList<>(byTag.values());
        out.sort((a, b) -> Integer.compare((int) b.get("count"), (int) a.get("count")));
        return out.size() > 12 ? new ArrayList<>(out.subList(0, 12)) : out;
    }

    private Set<String> selfWeakTags(IvSession s) {
        Set<String> set = new HashSet<>();
        if (s.selfWeak != null) {
            for (Map<String, Object> w : s.selfWeak) set.add(String.valueOf(w.get("tag")));
        }
        return set;
    }

    /* ============================================================
       会话与题目状态
       ============================================================ */

    private IvSession own(String uid, String sessionId) {
        if (uid == null || uid.isBlank()) throw ApiException.unauthorized("请先登录");
        IvSession s = sessions.get(sessionId);
        if (s == null) throw ApiException.notFound("面试官会话不存在或已过期");
        if (!s.ownerId.equals(uid)) throw ApiException.forbidden("只能查看自己的面试官会话");
        return s;
    }

    /** 组卷：指定岗位取该岗位题，all/未知岗位跨岗位随机。 */
    private List<Kb.Question> pickPool(String positionId, Integer qCount) {
        int n = Math.max(1, Math.min(5, qCount == null ? 3 : qCount));
        List<Kb.Question> pool;
        if (positionId == null || positionId.isBlank() || "all".equals(positionId)) {
            pool = new ArrayList<>();
            for (Kb.Position p : kb.positions()) pool.addAll(kb.questions(p.id()));
        } else {
            pool = new ArrayList<>(kb.questions(positionId));
            if (pool.isEmpty()) {
                // 未知岗位退化为跨岗位，避免接口直接失败
                for (Kb.Position p : kb.positions()) pool.addAll(kb.questions(p.id()));
            }
        }
        List<Kb.Question> shuffled = new ArrayList<>(pool);
        java.util.Collections.shuffle(shuffled, random);
        return shuffled.subList(0, Math.min(n, shuffled.size()));
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(100, v));
    }

    /** 一道题的一位候选人：开局只 leak 一部分考点，其余藏着等追问（浅层/深层分层）。 */
    static final class IvQuestion {
        String qid;
        String qText;
        List<Kb.Point> allPoints;
        /** 开局就说出来的考点 tag（候选人「会的」）。 */
        final Set<String> leakedTags = new HashSet<>();
        /** 仍然藏着的考点 tag。 */
        final Set<String> hiddenTags = new HashSet<>();
        /** 藏着考点的层级：1=浅层（顺着开场白就能引出）、2=深层（要先挖出浅层才肯暴露）。 */
        final Map<String, Integer> depth = new HashMap<>();
        /** 通过追问挖出来的考点 tag。 */
        final Set<String> dugTags = new HashSet<>();
        int hiddenAtOpen;
        int deepAtOpen;
        final List<Round> rounds = new ArrayList<>();

        static IvQuestion open(Kb.Question q, SecureRandom random, String focusTag) {
            IvQuestion iq = open(q, random);
            // 专项盘问：把指定考点从「已说出」改成「浅层隐藏」，保证这一问一定值得挖
            String ft = focusTag == null ? "" : focusTag.trim();
            if (!ft.isEmpty() && iq.allPoints.stream().anyMatch(p -> ft.equals(p.tag()))) {
                iq.leakedTags.remove(ft);
                iq.hiddenTags.add(ft);
                iq.depth.put(ft, 1);
                int hid = iq.hiddenTags.size();
                int deep = (int) iq.depth.values().stream().filter(d -> d == 2).count();
                iq.hiddenAtOpen = hid;
                iq.deepAtOpen = deep;
            }
            return iq;
        }

        static IvQuestion open(Kb.Question q, SecureRandom random) {
            IvQuestion iq = new IvQuestion();
            iq.qid = q.id();
            iq.qText = q.q();
            iq.allPoints = q.points() == null ? List.of() : q.points();
            // 候选人开局只说得分最低的那部分（最多 40%）：要点 w 越大越核心，越可能被藏着
            List<Kb.Point> sorted = new ArrayList<>(iq.allPoints);
            sorted.sort(Comparator.comparingInt(p -> p.w()));
            int leakN = Math.max(1, (int) Math.round(sorted.size() * 0.4));
            for (int i = 0; i < Math.min(leakN, sorted.size()); i++) iq.leakedTags.add(sorted.get(i).tag());
            // 藏住的考点按 w 升序排列：前一半浅层（顺着话题能引出），后一半深层（要先聊开才暴露）
            List<Kb.Point> hidden = new ArrayList<>();
            for (Kb.Point p : iq.allPoints) {
                if (!iq.leakedTags.contains(p.tag())) hidden.add(p);
            }
            hidden.sort(Comparator.comparingInt(p -> p.w()));
            int shallowN = hidden.size() <= 1 ? hidden.size() : (hidden.size() + 1) / 2;
            for (int i = 0; i < hidden.size(); i++) {
                iq.hiddenTags.add(hidden.get(i).tag());
                iq.depth.put(hidden.get(i).tag(), i < shallowN ? 1 : 2);
            }
            iq.hiddenAtOpen = iq.hiddenTags.size();
            iq.deepAtOpen = (int) iq.depth.values().stream().filter(d -> d == 2).count();
            return iq;
        }

        Map<String, Object> view() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("qid", qid);
            m.put("q", qText);
            m.put("answer", openingAnswer());
            m.put("hiddenCount", hiddenAtOpen);
            m.put("deepCount", deepAtOpen);
            return m;
        }

        /** 开局回答：把 leak 的考点用「浅而飘」的话说出来，不碰隐藏考点。 */
        String openingAnswer() {
            StringBuilder sb = new StringBuilder();
            sb.append("嗯……这道题我大致了解。");
            int i = 1;
            for (String tag : leakedTags) {
                sb.append("第").append(i++).append("，我的经验是").append(tag).append("，具体就是按常规做法来就行。");
            }
            sb.append("其他的应该问题不大。");
            return sb.toString();
        }

        Round ask(String question) {
            Round r = new Round();
            r.ask = question.trim();
            r.structured = STRUCTURE_WORDS.stream().anyMatch(r.ask::contains);
            r.normalized = r.ask.replaceAll("[，。？?!！\\s]", "").toLowerCase();
            r.chain = rounds.size() + 1;

            // 命中检测：问题文本包含隐藏考点的任一关键词或考点 tag 本身
            List<String> hits = new ArrayList<>();
            for (Kb.Point p : allPoints) {
                if (!hiddenTags.contains(p.tag())) continue;
                boolean hit = r.normalized.contains(p.tag().replaceAll("[，。？?!！\\s]", "").toLowerCase());
                if (!hit && p.kw() != null) {
                    hit = p.kw().stream().anyMatch(k -> k != null && !k.isBlank()
                            && r.normalized.contains(k.replaceAll("[，。？?!！\\s]", "").toLowerCase()));
                }
                if (hit) hits.add(p.tag());
            }

            // 追问链分层：还没挖出任何浅层考点时，深层话题候选人会本能回避（只问中一个深层 → 避而不答）
            boolean shallowExists = depth.containsValue(1);
            r.gated = false;
            if (dugTags.isEmpty() && shallowExists && !hits.isEmpty()
                    && hits.stream().allMatch(t -> depth.getOrDefault(t, 1) == 2)) {
                r.gated = true;
                hits.clear();
            }

            for (String tag : hits) {
                hiddenTags.remove(tag);
                dugTags.add(tag);
            }
            r.hitTags = hits;
            r.depth = hits.stream().mapToInt(t -> depth.getOrDefault(t, 1)).max().orElse(0);
            if (r.depth == 0 && r.gated) r.depth = 2; // 被挡回的正是深层话题
            boolean repeat = lastAsk != null && lastAsk.equals(r.normalized);
            r.repeated = repeat;
            int chainBonus = hits.isEmpty() ? 0 : (r.chain >= 2 ? 5 : 0);
            r.quality = clamp(55 + 12 * hits.size() + (r.structured ? 8 : 0) + chainBonus - (repeat ? 10 : 0));
            r.reply = reply(hits, r.gated, repeat);
            // 提示随未命中升级：连续两问没收获后，给「方向性」提示而不是重复同一句模板
            int missBefore = (int) rounds.stream().filter(x -> x.hitTags == null || x.hitTags.isEmpty()).count();
            r.tip = tip(hits, r.structured, repeat, hiddenTags.size(), r.gated,
                    missBefore, leakedTags);
            rounds.add(r);
            lastAsk = r.normalized;
            return r;
        }

        private String lastAsk = null;

        /** 候选人回应：命中就「想起来」补充；没命中打太极；连续两问没收获会不耐烦；深层话题被挡回。 */
        private String reply(List<String> hits, boolean gated, boolean repeat) {
            if (gated) return "嗯……这个问题有点跳，我们先聊刚才说到的部分吧，那块我更熟一些。";
            if (hits.isEmpty()) {
                java.util.concurrent.ThreadLocalRandom rnd = java.util.concurrent.ThreadLocalRandom.current();
                if (repeat) return "这个问题我们刚才不是聊过了吗……好吧，我真的没准备更多了。";
                if (rounds.stream().filter(x -> x.hitTags == null || x.hitTags.isEmpty()).count() >= 2) {
                    return ESCALATE.get(rnd.nextInt(ESCALATE.size()));
                }
                return DEFLECT.get(rnd.nextInt(DEFLECT.size()));
            }
            boolean deep = hits.stream().anyMatch(t -> depth.getOrDefault(t, 1) == 2);
            StringBuilder sb = new StringBuilder(deep ? "再往深一层说——你这么一问我想起来了：" : "哦，你这么一问我想起来了——");
            for (String tag : hits) {
                sb.append("「").append(tag).append("」。");
            }
            sb.append("这块我确实该说到的。");
            return sb.toString();
        }

        private String tip(List<String> hits, boolean structured, boolean repeat, int left,
                           boolean gated, int missBefore, Set<String> leaked) {
            if (gated) return "深层要点现在还问不出来：候选人对没聊开的话题会本能回避——先把开场回答里的表层要点挖出来，再往深压。";
            if (repeat) return "这一问和上一问几乎一样——先听清候选人的回答，再决定往哪压。";
            if (!hits.isEmpty() && left == 0) return "漂亮，这题的要点全被你问出来了。";
            if (!hits.isEmpty()) {
                String d = hits.stream().anyMatch(t -> depth.getOrDefault(t, 1) == 2) ? "（深层）" : "";
                return "问出了「" + hits.get(0) + "」" + d + "。候选人手里还藏着 " + left + " 个要点。";
            }
            // 升级提示：连续两问以上没收获，把方向指到他开场说过的话上（开场内容是公开信息，不算漏答案）
            // 放在结构词建议之前——那句话前两问已经说过了，再重复没有信息量
            if (missBefore >= 2 && !leaked.isEmpty()) {
                String anchor = leaked.stream().findFirst().get();
                return "连续 " + missBefore + " 问都没碰到考点。换个打法：顺着他开场说的「" + anchor
                        + "」往下要细节、要边界、要代价——藏着的要点往往就贴在他说过的话旁边。";
            }
            if (!structured) return "没问出新东西。试试带结构词：为什么、边界、代价、对比、举个例子。";
            return "问法有结构但没碰到隐藏考点——换一个更具体的切入角度。";
        }

        Round last() {
            return rounds.isEmpty() ? null : rounds.get(rounds.size() - 1);
        }

        /** 一轮追问的完整记录。 */
        static final class Round {
            String ask;
            String normalized;
            String reply;
            List<String> hitTags;
            boolean structured;
            boolean repeated;
            boolean gated;
            /** 本轮挖到的最深层级：0 没挖到、1 浅层、2 深层。 */
            int depth;
            /** 本轮是该题的第几问（追问链深度）。 */
            int chain;
            int quality;
            String tip;
        }
    }

    static final class IvSession {
        String id;
        String ownerId;
        String posId;
        String posName;
        /** 专项盘问锁定的考点（空串 = 常规盘问）。 */
        String focusTag = "";
        /** 用户自己的历史缺失考点（互证用）：tag/count/q/quote。 */
        List<Map<String, Object>> selfWeak = new ArrayList<>();
        final List<IvQuestion> questions = new ArrayList<>();
        int qIndex = 0;
        int turnCount = 0;

        IvQuestion cur() {
            return qIndex < questions.size() ? questions.get(qIndex) : null;
        }

        /** 推进到下一题；已是最后一题返回 null 并把当前指针推过界。 */
        IvQuestion next() {
            if (qIndex < questions.size()) qIndex++;
            return cur();
        }
    }

    private static final List<String> STRUCTURE_WORDS = List.of(
            "为什么", "边界", "代价", "对比", "区别", "举个例子", "举例", "量化", "多少", "数据",
            "如果", "假设", "失败", "异常", "线上", "压测", "权衡");

    private static final List<String> DEFLECT = List.of(
            "这块……我平时没太留意，应该就是常规配置吧？",
            "嗯，这个说来话长——总之照文档做就行，没出过问题。",
            "这个我没实际处理过，感觉影响不大。",
            "应该说……大家都是这么做的，我沿用了团队的方案。",
            "这块有专门的中间件处理吧，我不太清楚细节。");

    /** 连续多问没收获时，候选人开始不耐烦——真实面试里这信号意味着该换话题了。 */
    private static final List<String> ESCALATE = List.of(
            "我说了，这块就是常规做法，真没什么可补充的了。",
            "这个问题……我们好像绕了一圈又回来了，我真的没准备更多。",
            "（候选人明显不耐烦）要不跳过这块？您问下一个问题可能更有收获。");
}
