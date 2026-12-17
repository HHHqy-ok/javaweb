package com.mocklens.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mocklens.domain.SessionEntity;
import com.mocklens.kb.Kb;
import com.mocklens.kb.KnowledgeBaseService;
import com.mocklens.repo.SessionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 能力成长分析：把分散在各场报告里的六维分数与失分标签聚合为成长画像。
 *
 * 设计原则：
 * 1. 只读复用已固化的 dimsJson / reportJson，不新增表、不改变评分口径；
 * 2. 所有查询以 ownerId 为边界，跨账号数据一律不可见；
 * 3. 空数据、脏数据、缺字段都返回结构完整的零值，前端无需判空。
 */
@Service
public class StatsService {

    private final SessionRepository sessions;
    private final KnowledgeBaseService kb;
    private final ObjectMapper mapper;

    /** 六维达标线：达到该分视为该维度已过关。 */
    private static final int TARGET = 75;

    public StatsService(SessionRepository sessions, KnowledgeBaseService kb, ObjectMapper mapper) {
        this.sessions = sessions;
        this.kb = kb;
        this.mapper = mapper;
    }

    /** 用户全部已完成的面试，时间正序（旧 → 新），便于算趋势与进步幅度。 */
    private List<SessionEntity> ordered(String ownerId) {
        List<SessionEntity> list = sessions
                .findByOwnerIdAndStatusOrderByStartedAtDesc(ownerId, "FINISHED");
        List<SessionEntity> asc = new ArrayList<>(list);
        Collections.reverse(asc);
        return asc;
    }

    /* ============================================================
       1. 能力总览
       ============================================================ */
    @Transactional(readOnly = true)
    public Map<String, Object> overview(String ownerId) {
        List<SessionEntity> all = ordered(ownerId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("count", all.size());

        if (all.isEmpty()) {
            out.put("avgTotal", 0);
            out.put("bestTotal", 0);
            out.put("firstTotal", 0);
            out.put("latestTotal", 0);
            out.put("delta", 0);
            out.put("momentum", "暂无数据");
            out.put("gradeDist", Map.of());
            out.put("posDist", Map.of());
            out.put("avgDims", Map.of());
            out.put("activeDays", 0);
            out.put("recent7", 0);
            out.put("totalQuestions", 0);
            out.put("totalTurns", 0);
            out.put("firstAt", null);
            out.put("lastAt", null);
            return out;
        }

        int sum = 0, best = 0, qCount = 0, turnCount = 0;
        Map<String, Integer> grades = new LinkedHashMap<>();
        Map<String, Integer> posDist = new LinkedHashMap<>();
        Map<String, Long> dimSum = new LinkedHashMap<>();
        Map<String, Integer> dimCnt = new LinkedHashMap<>();
        Set<String> days = new HashSet<>();
        long now = System.currentTimeMillis();

        for (SessionEntity s : all) {
            int total = s.getTotal() == null ? 0 : s.getTotal();
            sum += total;
            best = Math.max(best, total);
            grades.merge(nullToDash(s.getGrade()), 1, Integer::sum);
            posDist.merge(posName(s.getPositionId()), 1, Integer::sum);
            days.add(dayKey(s.getStartedAt()));

            Map<String, Object> dims = dimsOf(s);
            for (Map.Entry<String, Object> e : dims.entrySet()) {
                if (e.getValue() instanceof Number n) {
                    dimSum.merge(e.getKey(), n.longValue(), Long::sum);
                    dimCnt.merge(e.getKey(), 1, Integer::sum);
                }
            }
            Map<String, Object> rep = reportOf(s);
            qCount += asInt(rep.get("qCount"));
            turnCount += asInt(rep.get("turnCount"));
        }

        int first = all.get(0).getTotal() == null ? 0 : all.get(0).getTotal();
        int latest = all.get(all.size() - 1).getTotal() == null ? 0 : all.get(all.size() - 1).getTotal();
        int delta = latest - first;
        double slope = slope(all);

        out.put("avgTotal", Math.round(sum * 1f / all.size()));
        out.put("bestTotal", best);
        out.put("firstTotal", first);
        out.put("latestTotal", latest);
        out.put("delta", delta);
        out.put("slope", Math.round(slope * 100) / 100.0);
        out.put("momentum", momentum(delta, slope, all.size()));
        out.put("gradeDist", grades);
        out.put("posDist", posDist);
        out.put("avgDims", avgDims(dimSum, dimCnt));
        out.put("activeDays", days.size());
        out.put("recent7", (int) all.stream()
                .filter(s -> now - s.getStartedAt() <= 7L * 24 * 3600 * 1000).count());
        out.put("totalQuestions", qCount);
        out.put("totalTurns", turnCount);
        out.put("firstAt", all.get(0).getStartedAt());
        out.put("lastAt", all.get(all.size() - 1).getStartedAt());
        return out;
    }

    /* ============================================================
       2. 六维雷达画像
       ============================================================ */
    @Transactional(readOnly = true)
    public Map<String, Object> radar(String ownerId) {
        List<SessionEntity> all = ordered(ownerId);
        List<Kb.Dim> defs = kb.dims();

        Map<String, Long> sum = new LinkedHashMap<>();
        Map<String, Integer> cnt = new LinkedHashMap<>();
        Map<String, Integer> best = new LinkedHashMap<>();
        Map<String, Integer> latest = new LinkedHashMap<>();

        for (SessionEntity s : all) {
            Map<String, Object> dims = dimsOf(s);
            boolean isLast = s == all.get(all.size() - 1);
            for (Map.Entry<String, Object> e : dims.entrySet()) {
                if (!(e.getValue() instanceof Number n)) continue;
                int v = n.intValue();
                sum.merge(e.getKey(), (long) v, Long::sum);
                cnt.merge(e.getKey(), 1, Integer::sum);
                best.merge(e.getKey(), v, Math::max);
                if (isLast) latest.put(e.getKey(), v);
            }
        }

        List<Map<String, Object>> dims = new ArrayList<>();
        for (Kb.Dim d : defs) {
            int c = cnt.getOrDefault(d.key(), 0);
            int avg = c == 0 ? 0 : Math.round(sum.getOrDefault(d.key(), 0L) * 1f / c);
            int lv = latest.getOrDefault(d.key(), 0);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", d.key());
            m.put("name", d.name());
            m.put("en", d.en());
            m.put("desc", d.desc());
            m.put("avg", avg);
            m.put("latest", lv);
            m.put("delta", c == 0 ? 0 : lv - avg);
            m.put("peak", best.getOrDefault(d.key(), 0));
            m.put("target", TARGET);
            // 达标度封顶 100：达到目标线即视为过关，超出不再放大
            m.put("percent", Math.min(100, Math.round(avg * 100f / TARGET)));
            m.put("level", levelOf(avg));
            dims.add(m);
        }

        List<Map<String, Object>> byAvg = new ArrayList<>(dims);
        byAvg.sort((a, b) -> Integer.compare((int) b.get("avg"), (int) a.get("avg")));
        List<String> strong = new ArrayList<>();
        List<String> weak = new ArrayList<>();
        for (int i = 0; i < Math.min(2, byAvg.size()); i++) {
            if ((int) byAvg.get(i).get("avg") > 0) strong.add((String) byAvg.get(i).get("key"));
        }
        Collections.reverse(byAvg);
        for (int i = 0; i < Math.min(2, byAvg.size()); i++) {
            if ((int) byAvg.get(i).get("avg") > 0) weak.add((String) byAvg.get(i).get("key"));
        }

        long ready = dims.stream().filter(d -> (int) d.get("avg") >= TARGET).count();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("count", all.size());
        out.put("dims", dims);
        out.put("strong", strong);
        out.put("weak", weak);
        out.put("ready", ready);
        out.put("total", defs.size());
        out.put("advice", advice(strong, weak, ready, defs.size(), all.size()));
        return out;
    }

    /* ============================================================
       3. 能力趋势曲线
       ============================================================ */
    @Transactional(readOnly = true)
    public Map<String, Object> trend(String ownerId, int limit) {
        int n = Math.max(1, Math.min(50, limit));
        List<SessionEntity> all = ordered(ownerId);
        int from = Math.max(0, all.size() - n);
        List<SessionEntity> window = all.subList(from, all.size());

        List<Map<String, Object>> points = new ArrayList<>();
        Map<String, List<Object>> series = new LinkedHashMap<>();
        for (Kb.Dim d : kb.dims()) series.put(d.key(), new ArrayList<>());

        for (SessionEntity s : window) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("id", s.getId());
            p.put("at", s.getEndedAt() == null ? s.getStartedAt() : s.getEndedAt());
            p.put("total", s.getTotal() == null ? 0 : s.getTotal());
            p.put("grade", nullToDash(s.getGrade()));
            p.put("pos", s.getPositionId());
            p.put("posName", posName(s.getPositionId()));
            Map<String, Object> dims = dimsOf(s);
            p.put("dims", dims);
            points.add(p);
            for (String key : series.keySet()) {
                series.get(key).add(dims.getOrDefault(key, 0));
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("range", window.size());
        out.put("totalCount", all.size());
        out.put("points", points);
        out.put("series", series);
        out.put("slope", Math.round(slope(window) * 100) / 100.0);
        return out;
    }

    /* ============================================================
       4. 弱项聚合与复习建议
       ============================================================ */
    @Transactional(readOnly = true)
    public Map<String, Object> weakness(String ownerId) {
        List<SessionEntity> all = ordered(ownerId);

        // 统计每个缺失标签出现的场次与代表题
        Map<String, Integer> tagCount = new LinkedHashMap<>();
        Map<String, String> tagExample = new LinkedHashMap<>();
        Map<String, String> tagCat = new LinkedHashMap<>();
        for (SessionEntity s : all) {
            Map<String, Object> rep = reportOf(s);
            Object weakObj = rep.get("weak");
            if (!(weakObj instanceof List<?> weakList)) continue;
            for (Object item : weakList) {
                if (!(item instanceof Map<?, ?> w)) continue;
                Object missObj = w.get("missing");
                if (!(missObj instanceof List<?> tags)) continue;
                for (Object t : tags) {
                    if (t == null || t.toString().isBlank()) continue;
                    String tag = t.toString();
                    tagCount.merge(tag, 1, Integer::sum);
                    Object qObj = w.get("q");
                    tagExample.putIfAbsent(tag, qObj == null ? "" : qObj.toString());
                    Object catObj = w.get("cat");
                    if (catObj != null) tagCat.putIfAbsent(tag, catObj.toString());
                }
            }
        }

        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(tagCount.entrySet());
        sorted.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        List<Map<String, Object>> hotTags = new ArrayList<>();
        for (Map.Entry<String, Integer> e : sorted) {
            if (hotTags.size() >= 10) break;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("tag", e.getKey());
            m.put("count", e.getValue());
            m.put("q", tagExample.getOrDefault(e.getKey(), ""));
            m.put("cat", tagCat.getOrDefault(e.getKey(), ""));
            m.put("suggestion", suggest(e.getKey()));
            hotTags.add(m);
        }

        // 持续短板：均值低于目标线的维度
        Map<String, Object> avgDims = dimsOfAll(all);
        List<Map<String, Object>> focusDims = new ArrayList<>();
        for (Kb.Dim d : kb.dims()) {
            Object v = avgDims.get(d.key());
            if (v instanceof Number n && n.intValue() < TARGET) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("key", d.key());
                m.put("name", d.name());
                m.put("avg", n.intValue());
                m.put("task", DIM_TASK.getOrDefault(d.key(), "结合报告证据链，重做本维度的失分题并复述。"));
                focusDims.add(m);
            }
        }
        focusDims.sort((a, b) -> Integer.compare((int) a.get("avg"), (int) b.get("avg")));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("count", all.size());
        out.put("tagKinds", tagCount.size());
        out.put("hotTags", hotTags);
        out.put("focusDims", focusDims);
        out.put("target", TARGET);
        out.put("advice", (all.size() < 2 || tagCount.isEmpty())
                ? "数据不足，完成两场以上模拟面试后即可看到跨场次的弱项归纳。"
                : "优先补齐「" + focusDims.stream().map(d -> (String) d.get("name")).limit(2).reduce((a, b) -> a + "、" + b).orElse("") + "」，并按高频缺失考点复习。");
        return out;
    }

    /* ============================================================
       工具方法
       ============================================================ */
    private static final Map<String, String> DIM_TASK = Map.of(
            "tech", "把失分题的核心考点抄成卡片，合上答案口述一遍再对照缺项。",
            "depth", "每个回答补一句边界与代价：什么情况下不成立、代价是什么。",
            "logic", "统一用「结论 → 三点 → 收口」结构，先写 3 个关键词再开口。",
            "expr", "录音三遍，控制在 200 字/分，砍掉填充词，每句不超过 40 字。",
            "comm", "找同伴追问两次，练「补充新信息」而不是重复原话。",
            "match", "把口语换成岗位术语：后端说池化/幂等/JVM，前端说 LCP/合成层/分包。"
    );

    private static final Map<String, String> TAG_HINT = Map.ofEntries(
            Map.entry("原理", "补原理：从「是什么」讲到「为什么这样设计」。"),
            Map.entry("机制", "补机制：把内部流程按步骤串起来讲。"),
            Map.entry("边界", "补边界：说明适用条件与失效场景。"),
            Map.entry("权衡", "补权衡：讲清取舍依据和代价。"),
            Map.entry("数字", "补量化：给出可核对的指标或数量级。"),
            Map.entry("案例", "补案例：用一个真实项目经历支撑结论。"),
            Map.entry("结构", "补结构：结论先行，分点陈述。"),
            Map.entry("术语", "补术语：使用目标岗位的规范表达。")
    );

    private String suggest(String tag) {
        for (Map.Entry<String, String> e : TAG_HINT.entrySet()) {
            if (tag.contains(e.getKey())) return e.getValue();
        }
        return "回看该题知识单元的优秀回答骨架，合上后复述并对照缺项。";
    }

    private String advice(List<String> strong, List<String> weak, long ready,
                          int total, int count) {
        if (count == 0) return "完成第一场模拟面试后，这里会生成你的六维能力画像。";
        if (ready == total) return "六个维度均已达标，建议挑战更高难度或换一个岗位继续练。";
        StringBuilder sb = new StringBuilder();
        if (!weak.isEmpty()) {
            sb.append("当前最需要补的是「").append(namesOf(weak)).append("」；");
        }
        if (!strong.isEmpty()) {
            sb.append("你的优势在「").append(namesOf(strong)).append("」，可作为答题主打方向。");
        }
        if (sb.length() == 0) sb.append("继续完成几场面试，画像会随数据变得更准确。");
        return sb.toString();
    }

    private String namesOf(List<String> keys) {
        List<String> names = new ArrayList<>();
        for (String k : keys) {
            kb.dims().stream().filter(d -> d.key().equals(k)).findFirst()
                    .ifPresent(d -> names.add(d.name()));
        }
        return String.join("、", names);
    }

    private String levelOf(int avg) {
        if (avg >= 85) return "优秀";
        if (avg >= TARGET) return "达标";
        if (avg >= 60) return "待提升";
        return "薄弱";
    }

    private Map<String, Object> avgDims(Map<String, Long> sum, Map<String, Integer> cnt) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Long> e : sum.entrySet()) {
            int c = cnt.getOrDefault(e.getKey(), 1);
            out.put(e.getKey(), Math.round(e.getValue() * 1f / c));
        }
        return out;
    }

    private Map<String, Object> dimsOfAll(List<SessionEntity> all) {
        Map<String, Long> sum = new LinkedHashMap<>();
        Map<String, Integer> cnt = new LinkedHashMap<>();
        for (SessionEntity s : all) {
            for (Map.Entry<String, Object> e : dimsOf(s).entrySet()) {
                if (e.getValue() instanceof Number n) {
                    sum.merge(e.getKey(), n.longValue(), Long::sum);
                    cnt.merge(e.getKey(), 1, Integer::sum);
                }
            }
        }
        return avgDims(sum, cnt);
    }

    /** 最小二乘斜率：总分随场次序号的变化，正值代表整体在进步。 */
    private double slope(List<SessionEntity> list) {
        int n = list.size();
        if (n < 2) return 0;
        double sx = 0, sy = 0, sxy = 0, sxx = 0;
        for (int i = 0; i < n; i++) {
            int y = list.get(i).getTotal() == null ? 0 : list.get(i).getTotal();
            sx += i;
            sy += y;
            sxy += i * y;
            sxx += i * i;
        }
        double denom = n * sxx - sx * sx;
        return denom == 0 ? 0 : (n * sxy - sx * sy) / denom;
    }

    private String momentum(int delta, double slope, int count) {
        if (count < 2) return "样本不足";
        if (delta > 3 || slope > 1.5) return "稳步进步";
        if (delta < -3 || slope < -1.5) return "需要加强";
        return "基本平稳";
    }

    private Map<String, Object> dimsOf(SessionEntity s) {
        if (s.getDimsJson() == null || s.getDimsJson().isBlank()) return Map.of();
        Map<String, Object> m = parse(s.getDimsJson());
        return m == null ? Map.of() : m;
    }

    private Map<String, Object> reportOf(SessionEntity s) {
        if (s.getReportJson() == null || s.getReportJson().isBlank()) return Map.of();
        Map<String, Object> m = parse(s.getReportJson());
        return m == null ? Map.of() : m;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parse(String json) {
        try {
            return mapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (Exception e) {
            // 历史脏数据不应让整个统计接口 500
            return Map.of();
        }
    }

    private String posName(String id) {
        return kb.position(id).map(Kb.Position::name).orElse(id == null ? "-" : id);
    }

    private String dayKey(long ts) {
        return Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate().toString();
    }

    private static String nullToDash(String s) {
        return s == null || s.isBlank() ? "-" : s;
    }

    private static int asInt(Object o) {
        return o instanceof Number n ? n.intValue() : 0;
    }
}
