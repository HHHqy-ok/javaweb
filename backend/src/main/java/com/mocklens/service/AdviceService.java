package com.mocklens.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mocklens.common.ApiException;
import com.mocklens.domain.SessionEntity;
import com.mocklens.domain.UserEntity;
import com.mocklens.kb.Kb;
import com.mocklens.kb.KnowledgeBaseService;
import com.mocklens.llm.LlmClient;
import com.mocklens.repo.SessionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 选岗决策建议：把「历史成绩 + 六维画像 + 业务线白名单」合成为可执行的下一步。
 *
 * 与 StatsService 同构的设计原则：
 * 1. 只读复用已固化的 total / grade / dimsJson，不新增表、不重新算分；
 * 2. 所有查询以 ownerId 为边界，跨账号数据一律不可见；
 * 3. 空数据返回结构完整的零值计划，前端无需判空。
 *
 * 三个能力：
 * - positions：岗位适配度排行，告诉用户「先练哪个岗」；
 * - next：下一场训练计划，给出岗位、强度、题量、聚焦维度与岗位化追问风格提示；
 * - ask：选岗追问——选完岗之后，围绕这个岗继续向选岗顾问提问。
 */
@Service
public class AdviceService {

    private final SessionRepository sessions;
    private final KnowledgeBaseService kb;
    private final ObjectMapper mapper;
    private final LlmClient llm;

    /** 视为「已达标」的维度分界线，与 StatsService.TARGET 保持一致。 */
    private static final int TARGET = 75;

    public AdviceService(SessionRepository sessions, KnowledgeBaseService kb,
                         ObjectMapper mapper, LlmClient llm) {
        this.sessions = sessions;
        this.kb = kb;
        this.mapper = mapper;
        this.llm = llm;
    }

    /* ============================================================
       1. 岗位适配度排行
       ============================================================ */
    @Transactional(readOnly = true)
    public Map<String, Object> positions(String ownerId, String biz) {
        List<SessionEntity> all = finished(ownerId);
        List<String> allowed = allowedPositions(biz);

        // 按岗位聚合历史表现
        Map<String, List<SessionEntity>> byPos = new LinkedHashMap<>();
        for (SessionEntity s : all) {
            String pid = s.getPositionId();
            if (pid == null || !allowed.contains(pid)) continue;
            byPos.computeIfAbsent(pid, k -> new ArrayList<>()).add(s);
        }
        // 跨场次的六维均值：用于「加权适配」而非只看总分
        Map<String, Double> dimAvg = dimAverage(all);

        record Fit(Map<String, Object> item, double score) {}
        List<Fit> fits = new ArrayList<>();
        for (String pid : allowed) {
            Kb.Position pos = kb.position(pid).orElse(null);
            if (pos == null) continue;
            List<SessionEntity> list = byPos.getOrDefault(pid, List.of());
            int times = list.size();
            int best = 0, sum = 0;
            for (SessionEntity s : list) {
                int t = s.getTotal() == null ? 0 : s.getTotal();
                sum += t;
                best = Math.max(best, t);
            }
            int avg = times == 0 ? 0 : Math.round(sum * 1f / times);
            // 加权适配分：历史均分为主，叠加岗位权重维度上的能力倾向
            double weighted = weightedFit(pos, dimAvg);
            double score = times == 0
                    ? Math.round(weighted * 0.6)          // 没练过：按能力倾向给保守参考分
                    : Math.round(avg * 0.7 + weighted * 0.3);

            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", pos.id());
            m.put("name", pos.name());
            m.put("short", pos.shortName());
            m.put("group", pos.group());
            m.put("tag", pos.tag());
            m.put("color", pos.color());
            m.put("salary", pos.salary());
            m.put("times", times);
            m.put("avg", avg);
            m.put("best", best);
            m.put("fit", (int) score);
            m.put("level", fitLevel((int) score, times));
            m.put("action", action(times, avg));
            m.put("reason", reason(pos, times, avg, dimAvg));
            fits.add(new Fit(m, score));
        }
        fits.sort((a, b) -> Double.compare(b.score(), a.score()));

        List<Map<String, Object>> items = new ArrayList<>();
        for (Fit f : fits) items.add(f.item());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("biz", biz == null || biz.isBlank() ? "all" : biz);
        out.put("sessions", all.size());
        out.put("positions", items);
        out.put("advice", adviceText(items, all.size()));
        return out;
    }

    /* ============================================================
       2. 下一场训练计划
       ============================================================ */
    @Transactional(readOnly = true)
    public Map<String, Object> next(String ownerId, String biz) {
        List<SessionEntity> all = finished(ownerId);
        List<String> allowed = allowedPositions(biz);
        Map<String, Double> dimAvg = dimAverage(all);

        // 目标岗位：优先挑「适配度最高但还没练过/练得最好分最低」的岗位
        Kb.Position target = chooseTarget(all, allowed, dimAvg);
        Kb.BizLine line = kb.bizLine(biz).orElse(null);

        // 聚焦维度：该岗位权重最高且当前最薄弱的两个维度
        List<Map<String, Object>> focus = focusDims(target, dimAvg);
        List<String> focusKeys = focus.stream().map(m -> (String) m.get("key")).toList();

        int levelOrder = 0;
        if (line != null && line.defaultLevel() != null) {
            levelOrder = switch (line.defaultLevel()) {
                case "basic" -> 0;
                case "pressure" -> 2;
                default -> 1;
            };
        }
        String level = new String[]{"basic", "standard", "pressure"}[levelOrder];
        int count = line != null && line.defaultCount() != null ? line.defaultCount() : 6;

        // 岗位化追问风格：取 caliber.comm 的要点，作为本场面试官的追问倾向
        String followStyle = target == null ? "" : followStyle(target);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("biz", line == null ? "personal" : line.id());
        out.put("bizName", line == null ? "个人练习" : line.name());
        out.put("scene", line == null ? "日常自学 / 持续提升" : line.scene());
        out.put("positionId", target == null ? null : target.id());
        out.put("positionName", target == null ? "—" : target.name());
        out.put("positionShort", target == null ? "—" : target.shortName());
        out.put("level", level);
        out.put("count", Math.max(1, Math.min(10, count)));
        out.put("focusDims", focusKeys);
        out.put("focusDetail", focus);
        out.put("followStyle", followStyle);
        out.put("source", "manual");
        out.put("why", why(target, focusKeys, all.size()));
        out.put("empty", all.isEmpty());
        return out;
    }

    /* ============================================================
       3. 选岗追问：选完岗之后，围绕这个岗继续向选岗顾问提问
       ============================================================ */
    /**
     * 选岗追问。带 positionId 时围绕该岗位回答（结合本人历史成绩）；
     * 不带时按适配度排行给跨岗位比较建议。
     * 模型可用时由模型作答，不可用/超时/异常时退回规则话术，接口不中断。
     */
    @Transactional(readOnly = true)
    public Map<String, Object> ask(UserEntity caller, String positionId, String question, String biz) {
        String q = question == null ? "" : question.trim();
        if (q.isEmpty()) throw ApiException.badRequest("请输入你想追问的问题");

        List<SessionEntity> all = finished(caller.getId());
        Map<String, Double> dimAvg = dimAverage(all);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("question", q);

        if (positionId != null && !positionId.isBlank()) {
            Kb.Position pos = kb.position(positionId)
                    .orElseThrow(() -> ApiException.badRequest("未知岗位：" + positionId));
            List<SessionEntity> mine = all.stream()
                    .filter(s -> positionId.equals(s.getPositionId())).toList();
            int times = mine.size();
            int best = 0, sum = 0;
            for (SessionEntity s : mine) {
                int t = s.getTotal() == null ? 0 : s.getTotal();
                sum += t;
                best = Math.max(best, t);
            }
            int avg = times == 0 ? 0 : Math.round(sum * 1f / times);
            double weighted = weightedFit(pos, dimAvg);
            int fit = (int) Math.round(times == 0 ? weighted * 0.6 : avg * 0.7 + weighted * 0.3);
            List<Map<String, Object>> focus = focusDims(pos, dimAvg);

            out.put("positionId", pos.id());
            out.put("positionName", pos.name());
            out.put("times", times);
            out.put("avg", avg);
            out.put("best", best);
            out.put("fit", fit);
            out.put("focusDims", focus);
            String[] r = reply(pos.name(), positionFacts(pos, times, avg, best, focus), q, all.size());
            out.put("source", r[0]);
            out.put("answer", r[1]);
            return out;
        }

        // 未指定岗位：按适配度给跨岗位比较建议（前 3 名），供用户横向追问
        List<String> allowed = allowedPositions(biz);
        record Cand(Kb.Position pos, int fit, int times, int avg) {}
        List<Cand> ranked = new ArrayList<>();
        for (String pid : allowed) {
            Kb.Position pos = kb.position(pid).orElse(null);
            if (pos == null) continue;
            List<SessionEntity> mine = all.stream().filter(s -> pid.equals(s.getPositionId())).toList();
            int times = mine.size(), sum = 0;
            for (SessionEntity s : mine) sum += s.getTotal() == null ? 0 : s.getTotal();
            int avg = times == 0 ? 0 : Math.round(sum * 1f / times);
            double weighted = weightedFit(pos, dimAvg);
            ranked.add(new Cand(pos,
                    (int) Math.round(times == 0 ? weighted * 0.6 : avg * 0.7 + weighted * 0.3),
                    times, avg));
        }
        ranked.sort((a, b) -> Integer.compare(b.fit(), a.fit()));
        List<Cand> top = ranked.subList(0, Math.min(3, ranked.size()));

        List<Map<String, Object>> candidates = new ArrayList<>();
        StringBuilder facts = new StringBuilder();
        for (Cand c : top) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.pos().id());
            m.put("name", c.pos().name());
            m.put("fit", c.fit());
            m.put("times", c.times());
            m.put("avg", c.avg());
            candidates.add(m);
            facts.append(c.pos().name()).append("：适配度 ").append(c.fit())
                    .append("，练过 ").append(c.times()).append(" 场，均分 ").append(c.avg()).append("；");
        }
        out.put("biz", biz == null || biz.isBlank() ? "all" : biz);
        out.put("candidates", candidates);
        String[] r = reply("选岗顾问", "候选人当前可选岗位排行（适配度降序）：" + facts
                + "学生总练习场次 " + all.size() + "。", q, all.size());
        out.put("source", r[0]);
        out.put("answer", r[1]);
        return out;
    }

    /** 组装岗位事实（JD / 权重维度 / 口径 / 薪资 / 本人成绩），供模型与规则话术共用。 */
    private String positionFacts(Kb.Position pos, int times, int avg, int best,
                                 List<Map<String, Object>> focus) {
        StringBuilder sb = new StringBuilder();
        sb.append("岗位：").append(pos.name());
        if (pos.salary() != null && !pos.salary().isBlank()) sb.append("，薪资区间 ").append(pos.salary());
        if (pos.jd() != null && !pos.jd().isEmpty()) {
            sb.append("。核心要求：").append(String.join("、", pos.jd().subList(0, Math.min(5, pos.jd().size()))));
        }
        if (pos.weight() != null && !pos.weight().isEmpty()) {
            List<String> ws = new ArrayList<>();
            for (Map.Entry<String, Double> e : pos.weight().entrySet()) {
                String name = kb.dims().stream().filter(d -> d.key().equals(e.getKey()))
                        .map(Kb.Dim::name).findFirst().orElse(e.getKey());
                ws.add(name + "权重" + Math.round(e.getValue() * 100) + "%");
            }
            sb.append("。评估口径：").append(String.join("、", ws));
        }
        sb.append("。本人已练 ").append(times).append(" 场，均分 ").append(avg)
                .append("，最高 ").append(best).append("。");
        if (!focus.isEmpty()) {
            List<String> fs = new ArrayList<>();
            for (Map<String, Object> f : focus) fs.add(f.get("name") + "（当前均分 " + f.get("avg") + "）");
            sb.append("当前薄弱维度：").append(String.join("、", fs)).append("。");
        }
        return sb.toString();
    }

    /** 先试模型，失败退回规则话术；返回 {来源, 正文}。 */
    private String[] reply(String role, String facts, String question, int totalSessions) {
        if (llm.available()) {
            try {
                String sys = "你是模拟面试系统的选岗顾问，语气直接务实，不堆形容词。"
                        + "只依据给定事实回答，可以给行动建议，不要编造事实，不超过 180 字，用中文。";
                String user = "【事实】" + facts + "\n【学生追问】" + question;
                String out = llm.chat(sys, user);
                if (out != null && !out.isBlank()) return new String[]{"ai", out.trim()};
            } catch (Exception ignored) {
                /* 模型不可用不阻塞选岗追问 */
            }
        }
        return new String[]{"kb", ruleReply(facts, question, totalSessions)};
    }

    /** 规则话术兜底：按追问意图分类作答。 */
    private String ruleReply(String facts, String question, int totalSessions) {
        String q = question.toLowerCase();
        if (question.contains("薪") || question.contains("钱") || q.contains("salary")) {
            return facts + "薪资只是参考，适配度和薄弱维度才是决定先练哪个岗的依据。";
        }
        if (question.contains("难") || question.contains("好进") || question.contains("卷")) {
            return facts + "难度感受因人而异：建议先用标准强度完整跑一场，拿真实数据说话，再决定要不要上强度。";
        }
        if (question.contains("准备") || question.contains("怎么") || question.contains("练")) {
            return facts + "准备路径：先补薄弱维度的知识条目，再按评估口径里权重最高的两项做专项重练，最后一周后全真模考一次对比分差。";
        }
        if (question.contains("适合") || question.contains("选") || question.contains("哪个")) {
            return facts + (totalSessions == 0
                    ? "目前还没有任何成绩，先练一场建立基线，再来比较哪个岗更适合你。"
                    : "从已有成绩看，适配度高的岗优先投入，适配度低的岗用少量场次探底即可。");
        }
        return facts + "建议结合自身情况判断：把追问聚焦到「这个岗看重什么、我现在差在哪、下一步练什么」，比泛泛比较更有用。";
    }

    /* ============================================================
       工具方法
       ============================================================ */

    private List<SessionEntity> finished(String ownerId) {
        List<SessionEntity> list = sessions
                .findByOwnerIdAndStatusOrderByStartedAtDesc(ownerId, "FINISHED");
        return list == null ? List.of() : list;
    }

    /** biz=all（默认）取全部岗位；否则只取该业务线白名单内的岗位。 */
    private List<String> allowedPositions(String biz) {
        List<String> all = kb.positions().stream().map(Kb.Position::id).toList();
        if (biz == null || biz.isBlank() || "all".equalsIgnoreCase(biz)) return all;
        Kb.BizLine line = kb.bizLine(biz).orElse(null);
        if (line == null || line.positions() == null) return all;
        return line.positions().stream().filter(all::contains).toList();
    }

    /** 跨全部已完成场次的六维均值。 */
    private Map<String, Double> dimAverage(List<SessionEntity> all) {
        Map<String, Double> sum = new LinkedHashMap<>();
        Map<String, Integer> cnt = new LinkedHashMap<>();
        for (SessionEntity s : all) {
            for (Map.Entry<String, Object> e : dimsOf(s).entrySet()) {
                if (e.getValue() instanceof Number n) {
                    sum.merge(e.getKey(), n.doubleValue(), Double::sum);
                    cnt.merge(e.getKey(), 1, Integer::sum);
                }
            }
        }
        Map<String, Double> out = new LinkedHashMap<>();
        for (Map.Entry<String, Double> e : sum.entrySet()) {
            out.put(e.getKey(), e.getValue() / Math.max(1, cnt.getOrDefault(e.getKey(), 1)));
        }
        return out;
    }

    /** 岗位权重 × 用户能力倾向：反映「这个岗看重的能力你强不强」。 */
    private double weightedFit(Kb.Position pos, Map<String, Double> dimAvg) {
        if (pos.weight() == null || pos.weight().isEmpty() || dimAvg.isEmpty()) return 0;
        double w = 0, acc = 0;
        for (Map.Entry<String, Double> e : pos.weight().entrySet()) {
            Double v = dimAvg.get(e.getKey());
            if (v == null) continue;
            w += e.getValue();
            acc += e.getValue() * v;
        }
        return w == 0 ? 0 : Math.round(acc / w);
    }

    /** 挑选目标岗位：练过但分低的岗优先补齐；都没练过则选能力倾向最高的岗。 */
    private Kb.Position chooseTarget(List<SessionEntity> all, List<String> allowed,
                                     Map<String, Double> dimAvg) {
        Map<String, List<SessionEntity>> byPos = new LinkedHashMap<>();
        for (SessionEntity s : all) {
            String pid = s.getPositionId();
            if (pid != null && allowed.contains(pid)) {
                byPos.computeIfAbsent(pid, k -> new ArrayList<>()).add(s);
            }
        }
        Kb.Position best = null;
        double bestScore = -1;
        for (String pid : allowed) {
            Kb.Position pos = kb.position(pid).orElse(null);
            if (pos == null) continue;
            List<SessionEntity> list = byPos.getOrDefault(pid, List.of());
            double avg = 0;
            for (SessionEntity s : list) avg += s.getTotal() == null ? 0 : s.getTotal();
            avg = list.isEmpty() ? 0 : avg / list.size();
            double weighted = weightedFit(pos, dimAvg);
            // 练得少、均分低、能力倾向高都提高优先级
            double score = weighted * 0.5 - avg * 0.5 - list.size() * 1.5;
            if (score > bestScore) { bestScore = score; best = pos; }
        }
        if (best != null) return best;
        return kb.positions().stream().findFirst().orElse(null);
    }

    /** 聚焦维度：岗位权重占比高、且当前低于达标线的维度，最多两个。 */
    private List<Map<String, Object>> focusDims(Kb.Position pos, Map<String, Double> dimAvg) {
        record Cand(String key, String name, double weight, double avg, double gap) {}
        List<Cand> cands = new ArrayList<>();
        if (pos != null && pos.weight() != null) {
            for (Map.Entry<String, Double> e : pos.weight().entrySet()) {
                String key = e.getKey();
                double avg = dimAvg.getOrDefault(key, 0d);
                String name = kb.dims().stream().filter(d -> d.key().equals(key))
                        .map(Kb.Dim::name).findFirst().orElse(key);
                // gap：离达标线越远越该补；没数据(avg=0)也视为需要练
                double gap = (TARGET - avg) * e.getValue();
                cands.add(new Cand(key, name, e.getValue(), avg, gap));
            }
        }
        cands.sort((a, b) -> Double.compare(b.gap(), a.gap()));
        List<Map<String, Object>> out = new ArrayList<>();
        for (Cand c : cands) {
            if (out.size() >= 2) break;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", c.key());
            m.put("name", c.name());
            m.put("weight", c.weight());
            m.put("avg", Math.round(c.avg()));
            m.put("belowTarget", c.avg() < TARGET);
            out.add(m);
        }
        return out;
    }

    /** 从岗位 caliber.comm 提炼一句追问风格提示（去掉口径解释的套话）。 */
    private String followStyle(Kb.Position pos) {
        if (pos.caliber() == null) return "";
        String comm = pos.caliber().getOrDefault("comm", "");
        if (comm.isBlank()) return "";
        // 取第一个句号前的要点，保持简短
        int dot = comm.indexOf('。');
        String brief = dot > 0 ? comm.substring(0, dot) : comm;
        return brief.length() > 60 ? brief.substring(0, 60) + "…" : brief;
    }

    private String fitLevel(int score, int times) {
        if (times == 0) return "未练习";
        if (score >= 85) return "优势岗";
        if (score >= 70) return "可主攻";
        if (score >= 55) return "需巩固";
        return "待提升";
    }

    private String action(int times, int avg) {
        if (times == 0) return "建议先试练一场再判断";
        if (avg >= 85) return "保持手感，挑战更高强度";
        if (avg >= 70) return "作为主攻岗位继续刷分";
        return "针对弱项补练后再重试";
    }

    private String reason(Kb.Position pos, int times, int avg, Map<String, Double> dimAvg) {
        if (times == 0) {
            double w = weightedFit(pos, dimAvg);
            return dimAvg.isEmpty()
                    ? "暂未练习该岗位，先完成一场建立基线。"
                    : "暂未练习该岗位，从你现有能力看约匹配 " + (int) w + " 分，建议试练。";
        }
        return "已练 " + times + " 场，均分 " + avg + "，按该岗位核心能力加权后给出适配度。";
    }

    private String adviceText(List<Map<String, Object>> items, int sessionCount) {
        if (items.isEmpty()) return "当前业务线没有可用岗位。";
        Map<String, Object> top = items.get(0);
        if (sessionCount == 0) {
            return "还没有面试记录，建议从「" + top.get("name") + "」开始，先建立能力基线。";
        }
        return "优先练「" + top.get("name") + "」（适配度 " + top.get("fit") + "）；"
                + "其余岗位按排行依次安排，聚焦各自的薄弱维度。";
    }

    private String why(Kb.Position target, List<String> focusKeys, int count) {
        if (target == null) return "知识库暂无岗位，请检查配置。";
        if (count == 0) return "首次训练：按业务线默认配置起步，先熟悉流程。";
        return "针对「" + target.shortName() + "」的权重维度，"
                + (focusKeys.isEmpty() ? "保持当前强度巩固" : "重点补 " + String.join("、", focusKeys))
                + "，并用该岗位的追问风格压测。";
    }

    private Map<String, Object> dimsOf(SessionEntity s) {
        if (s.getDimsJson() == null || s.getDimsJson().isBlank()) return Map.of();
        try {
            Map<String, Object> m = mapper.readValue(s.getDimsJson(),
                    new TypeReference<LinkedHashMap<String, Object>>() {});
            return m == null ? Map.of() : m;
        } catch (Exception e) {
            return Map.of();
        }
    }
}
