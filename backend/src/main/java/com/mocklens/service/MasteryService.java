package com.mocklens.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mocklens.domain.SessionEntity;
import com.mocklens.domain.TurnEntity;
import com.mocklens.repo.GoalRepository;
import com.mocklens.repo.SessionRepository;
import com.mocklens.repo.TurnRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 考点掌握度追踪与目标达成预测（v2.1）。
 *
 * 掌握度采用贝叶斯知识追踪（BKT, Corbett & Anderson 1995）的简化实现：
 * 对每个考点按时间顺序吸收「命中 / 缺失」证据，维护潜在掌握概率 P(L)，
 * 并按艾宾浩斯遗忘半衰期对久未练习的考点做衰减。
 *
 * 设计原则：
 * 1. 只读复用已固化的 turn.analysisJson，不新增表、不改评分口径；
 * 2. 所有查询以 ownerId 为边界，跨账号数据一律不可见；
 * 3. 空数据、脏数据、缺字段都返回结构完整的零值，前端无需判空。
 */
@Service
public class MasteryService {

    private final SessionRepository sessions;
    private final TurnRepository turns;
    private final GoalRepository goals;
    private final ObjectMapper mapper;

    /** BKT 参数：先验掌握率、单次练习学习率、失误率、猜对率。 */
    public static final double PRIOR = 0.10;
    static final double LEARN = 0.22;
    static final double SLIP = 0.10;
    static final double GUESS = 0.18;
    /** 遗忘半衰期（天）：45 天不练，掌握概率减半。 */
    static final double HALF_LIFE_DAYS = 45.0;

    /** 默认目标分：用户没有设置目标时的预测基准，与 StatsService.TARGET 保持一致。 */
    private static final int DEFAULT_TARGET = 75;

    public MasteryService(SessionRepository sessions, TurnRepository turns,
                          GoalRepository goals, ObjectMapper mapper) {
        this.sessions = sessions;
        this.turns = turns;
        this.goals = goals;
        this.mapper = mapper;
    }

    private List<SessionEntity> ordered(String ownerId) {
        List<SessionEntity> list = sessions
                .findByOwnerIdAndStatusOrderByStartedAtDesc(ownerId, "FINISHED");
        List<SessionEntity> asc = new ArrayList<>(list);
        Collections.reverse(asc);
        return asc;
    }

    /* ============================================================
       1. 考点掌握度
       ============================================================ */
    @Transactional(readOnly = true)
    public Map<String, Object> mastery(String ownerId) {
        List<SessionEntity> all = ordered(ownerId);

        Map<String, Double> p = new LinkedHashMap<>();
        Map<String, int[]> stat = new LinkedHashMap<>();   // [obs, hits]
        Map<String, Long> lastSeen = new LinkedHashMap<>();

        for (SessionEntity s : all) {
            for (TurnEntity t : turns.findBySessionIdOrderByIdAsc(s.getId())) {
                Map<String, Object> a = analysisOf(t);
                if (a == null) continue;
                long at = t.getCreatedAt() > 0 ? t.getCreatedAt() : s.getStartedAt();
                absorb(p, stat, lastSeen, a.get("hits"), true, at);
                absorb(p, stat, lastSeen, a.get("misses"), false, at);
            }
        }

        long now = System.currentTimeMillis();
        List<Map<String, Object>> tags = new ArrayList<>();
        double sum = 0;
        int weak = 0, solid = 0;

        for (Map.Entry<String, Double> e : p.entrySet()) {
            int[] c = stat.get(e.getKey());
            double mastery = decay(e.getValue(), lastSeen.get(e.getKey()), now);
            int v = (int) Math.round(mastery * 100);
            sum += v;
            if (v < 60) weak++;
            if (v >= 80) solid++;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("tag", e.getKey());
            m.put("mastery", v);
            m.put("obs", c[0]);
            m.put("hits", c[1]);
            m.put("misses", c[0] - c[1]);
            m.put("lastSeen", lastSeen.get(e.getKey()));
            m.put("level", levelOf(v));
            tags.add(m);
        }

        // 最薄弱的排前面，矩阵一眼看到该补什么
        tags.sort((a, b) -> Integer.compare((int) a.get("mastery"), (int) b.get("mastery")));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("count", all.size());
        out.put("tagKinds", tags.size());
        out.put("avgMastery", tags.isEmpty() ? 0 : (int) Math.round(sum / tags.size()));
        out.put("weakCount", weak);
        out.put("solidCount", solid);
        out.put("tags", tags);
        out.put("advice", advice(all.size(), tags, weak));
        return out;
    }

    /**
     * 吸收一次证据：hit 视为答对，missing 视为答错。
     * analysisJson 是 Analysis 记录的直接序列化：hits/misses 是 [{"tag":...}] 对象数组，兼容纯字符串。
     */
    private void absorb(Map<String, Double> p, Map<String, int[]> stat,
                        Map<String, Long> lastSeen, Object tags, boolean hit, long at) {
        if (!(tags instanceof List<?> list)) return;
        for (Object o : list) {
            String tag = tagOf(o);
            if (tag.isEmpty() || tag.length() > 40) continue;
            double cur = p.getOrDefault(tag, PRIOR);
            p.put(tag, bkt(cur, hit));
            int[] c = stat.computeIfAbsent(tag, k -> new int[2]);
            c[0]++;
            if (hit) c[1]++;
            lastSeen.merge(tag, at, Math::max);
        }
    }

    /** 元素可能是 {"tag":...}（Analysis 序列化）或纯字符串（analysisBrief 口径）。 */
    private String tagOf(Object o) {
        if (o instanceof Map<?, ?> m) {
            Object tag = m.get("tag");
            return tag == null ? "" : tag.toString().trim();
        }
        return o == null ? "" : o.toString().trim();
    }

    /** BKT 单步更新：先学习转移，再按贝叶斯法则修正观测噪声（slip/guess）。 */
    public static double bkt(double pL, boolean correct) {
        double post = pL + (1 - pL) * LEARN;
        double cond;
        if (correct) {
            cond = post * (1 - SLIP) / (post * (1 - SLIP) + (1 - post) * GUESS);
        } else {
            cond = post * SLIP / (post * SLIP + (1 - post) * (1 - GUESS));
        }
        return Math.max(0.01, Math.min(0.98, cond));
    }

    /** 艾宾浩斯遗忘：距最近一次练习天数越久，掌握概率越低，半衰期 45 天。 */
    public static double decay(double p, Long lastSeen, long now) {
        if (lastSeen == null) return p;
        double days = Math.max(0, (now - lastSeen) / 86400000.0);
        return p * Math.exp(-days * Math.log(2) / HALF_LIFE_DAYS);
    }

    /* ============================================================
       2. 目标达成预测（最小二乘线性回归）
       ============================================================ */
    @Transactional(readOnly = true)
    public Map<String, Object> forecast(String ownerId) {
        List<SessionEntity> all = ordered(ownerId);
        List<Integer> ys = new ArrayList<>();
        for (SessionEntity s : all) ys.add(s.getTotal() == null ? 0 : s.getTotal());

        int target = DEFAULT_TARGET;
        var g = goals.findByOwnerIdOrderByCreatedAtDesc(ownerId);
        if (!g.isEmpty()) {
            target = Math.max(30, Math.min(100, g.get(0).getTargetScore()));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("count", ys.size());
        out.put("target", target);
        out.put("latest", ys.isEmpty() ? 0 : ys.get(ys.size() - 1));

        if (ys.size() < 2) {
            out.put("enough", false);
            out.put("slope", 0);
            out.put("predictSessions", null);
            out.put("predictedAt", null);
            out.put("r2", 0);
            out.put("message", "完成两场以上模拟面试后，这里会按你的成绩趋势预测目标达成时间。");
            return out;
        }

        double[] fit = regress(ys);
        double slope = fit[0];
        int latest = ys.get(ys.size() - 1);
        out.put("slope", Math.round(slope * 100) / 100.0);
        out.put("r2", Math.round(fit[2] * 100) / 100.0);
        out.put("enough", true);

        if (latest >= target) {
            out.put("achieved", true);
            out.put("predictSessions", 0);
            out.put("predictedAt", null);
            out.put("message", "最近一场已达到目标分 " + target + "，可以调高目标或换更难的岗位继续挑战。");
            return out;
        }
        out.put("achieved", false);

        if (slope < 0.2) {
            out.put("predictSessions", null);
            out.put("predictedAt", null);
            // 结论口径统一：拟合度不足（R²<0.5）时先承认趋势不可靠，再谈下滑
            boolean noisy = fit[2] < 0.5;
            out.put("message", slope <= -0.2
                    ? (noisy
                        ? "近几场成绩起伏较大，暂时看不出可靠趋势；先按弱项清单补考点，多练几场趋势稳定后再给预测。"
                        : "近几场成绩在下滑，先按弱项清单补考点，趋势回升后会重新给出预测。")
                    : "近几场成绩基本平稳，按当前斜率还看不到明确的达标时间，多练几场建立趋势。");
            return out;
        }

        int need = (int) Math.ceil((target - latest) / slope);
        need = Math.max(1, Math.min(200, need));

        // 用平均场次间隔折算日期
        long gap = avgGapMs(all);
        Long predictedAt = null;
        if (gap > 0) {
            long base = all.get(all.size() - 1).getEndedAt() == null
                    ? all.get(all.size() - 1).getStartedAt() : all.get(all.size() - 1).getEndedAt();
            predictedAt = base + gap * need;
        }

        out.put("predictSessions", need);
        out.put("predictedAt", predictedAt);
        out.put("message", "按当前每场 +" + Math.round(slope * 100) / 100.0
                + " 分的趋势，预计再练 " + need + " 场可达标"
                + (predictedAt == null ? "。" : "（约 " + LocalDate.ofInstant(
                        Instant.ofEpochMilli(predictedAt), ZoneId.systemDefault()) + " 前后）。")
                + (fit[2] < 0.5 ? " 注意：目前波动较大，预测仅供参考。" : ""));
        return out;
    }

    /** 简单线性回归：返回 [斜率, 截距, R²]。 */
    public static double[] regress(List<Integer> ys) {
        int n = ys.size();
        double sx = 0, sy = 0, sxx = 0, sxy = 0;
        for (int i = 0; i < n; i++) {
            double x = i;
            double y = ys.get(i);
            sx += x; sy += y; sxx += x * x; sxy += x * y;
        }
        double denom = n * sxx - sx * sx;
        double slope = denom == 0 ? 0 : (n * sxy - sx * sy) / denom;
        double intercept = (sy - slope * sx) / n;

        double ssTot = 0, ssRes = 0;
        double mean = sy / n;
        for (int i = 0; i < n; i++) {
            double y = ys.get(i);
            double pred = slope * i + intercept;
            ssTot += (y - mean) * (y - mean);
            ssRes += (y - pred) * (y - pred);
        }
        double r2 = ssTot == 0 ? 1 : Math.max(0, 1 - ssRes / ssTot);
        return new double[]{slope, intercept, r2};
    }

    private long avgGapMs(List<SessionEntity> all) {
        if (all.size() < 2) return 0;
        long sum = 0;
        for (int i = 1; i < all.size(); i++) {
            long prev = all.get(i - 1).getEndedAt() == null
                    ? all.get(i - 1).getStartedAt() : all.get(i - 1).getEndedAt();
            long cur = all.get(i).getEndedAt() == null
                    ? all.get(i).getStartedAt() : all.get(i).getEndedAt();
            sum += Math.max(0, cur - prev);
        }
        return sum / (all.size() - 1);
    }

    /* ============================================================
       私有工具
       ============================================================ */
    private Map<String, Object> analysisOf(TurnEntity t) {
        String json = t.getAnalysisJson();
        if (json == null || json.isBlank()) return null;
        try {
            return mapper.readValue(json, new TypeReference<Map<String, Object>>() { });
        } catch (Exception e) {
            return null;
        }
    }

    private String levelOf(int v) {
        if (v >= 80) return "扎实";
        if (v >= 60) return "掌握";
        if (v >= 40) return "待提升";
        return "薄弱";
    }

    private String advice(int sessions, List<Map<String, Object>> tags, int weak) {
        if (sessions == 0) return "完成第一场模拟面试后，这里会按你的作答逐考点计算掌握度。";
        if (tags.isEmpty()) return "暂无考点证据，正常完成作答后即可生成掌握度矩阵。";
        String weakest = (String) tags.get(0).get("tag");
        if (weak == 0) return "所有考点掌握度均达标，保持练习节奏防遗忘即可。";
        return "有 " + weak + " 个考点掌握度偏低，优先从「" + weakest + "」补起：重做相关题并对照证据链复述。";
    }
}
