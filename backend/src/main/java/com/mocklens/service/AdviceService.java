package com.mocklens.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mocklens.domain.SessionEntity;
import com.mocklens.kb.Kb;
import com.mocklens.kb.KnowledgeBaseService;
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
 * 两个能力：
 * - positions：岗位适配度排行，告诉用户「先练哪个岗」；
 * - next：下一场训练计划，给出岗位、强度、题量、聚焦维度与岗位化追问风格提示。
 */
@Service
public class AdviceService {

    private final SessionRepository sessions;
    private final KnowledgeBaseService kb;
    private final ObjectMapper mapper;

    /** 视为「已达标」的维度分界线，与 StatsService.TARGET 保持一致。 */
    private static final int TARGET = 75;

    public AdviceService(SessionRepository sessions, KnowledgeBaseService kb, ObjectMapper mapper) {
        this.sessions = sessions;
        this.kb = kb;
        this.mapper = mapper;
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
