package com.mocklens;

import com.mocklens.engine.Analysis;
import com.mocklens.engine.ScoringEngine;
import com.mocklens.kb.Kb;
import com.mocklens.kb.KnowledgeBaseService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 追问引擎评测集：20 组固定输入（回答文本 × 轮次 × 上一轮追问类型），
 * 断言 decide() 的决策与设计规则一致。每组先校验覆盖率前提，前提不成立即报错，
 * 避免关键词失配导致"假通过"。答辩可引用：追问方向可复现、评测 20/20 通过。
 * <p>
 * 覆盖规则（ScoringEngine.decide）：
 * r0：cov≥0.7 且漏点≤1 → 提前换题(null)；cov&lt;0.12 且 len&lt;30 → hint；
 *     cov&lt;0.32 → hint；cov≥0.58 且 len≥60 → deep；其余 → edge。
 * r1：cov≥0.6 → 提前换题；lastType=deep→edge；edge→(cov&lt;0.32?hint:deep)；默认 deep。
 * r2：一律换题。
 * 注：覆盖率 = 命中要点权重/总权重；len&lt;45 时打折（0.8），&lt;25 打 0.55 折。
 */
@SpringBootTest
class FollowUpEngineEvalTest {

    @Autowired private KnowledgeBaseService kb;
    @Autowired private ScoringEngine engine;

    private Kb.Question q;
    private Kb.Position pos;
    private final List<String> report = new ArrayList<>();

    private void init() {
        if (q == null) {
            q = kb.question("be-01").orElseThrow();
            pos = kb.position("be").orElseThrow();
        }
    }

    private Analysis an(String text) {
        init();
        return engine.analyze(text, q, pos, null);
    }

    /** 断言覆盖前提成立（防止关键词失配让评测变成假通过），并返回该回答。 */
    private Analysis expectCov(String name, String text, double lo, double hi, int missLo, int missHi) {
        Analysis a = an(text);
        assertTrue(a.cov() >= lo && a.cov() <= hi,
                name + " 覆盖率前提不成立：实际 " + String.format("%.2f", a.cov()) + "，期望 [" + lo + "," + hi + "]");
        assertTrue(a.missTags().size() >= missLo && a.missTags().size() <= missHi,
                name + " 漏点数前提不成立：实际 " + a.missTags().size());
        return a;
    }

    private void check(String no, String name, Analysis a, int round, String lastType, String expect) {
        String got = engine.decide(a, round, lastType);
        if (expect == null) {
            assertNull(got, no + " " + name + "：期望换题(null)，实际 " + got);
        } else {
            assertEquals(expect, got, no + " " + name);
        }
        report.add(no + " | " + name + " | r" + round + " last=" + lastType
                + " | cov=" + String.format("%.2f", a.cov()) + " 漏" + a.missTags().size()
                + " | 期望 " + expect + " | 实际 " + got + " | " + (String.valueOf(expect).equals(String.valueOf(got)) ? "通过" : "失败"));
    }

    /* ---------- 固定回答语料（基于 be-01 四个要点构造） ---------- */

    /** 完全覆盖（1.0，漏 0）：四要点全命中，含 bonus（利特尔）。 */
    private static final String FULL = """
            结论先说：先看线程池的活跃线程、队列长度和等待时间，再判断是池子小还是下游慢。
            如果活跃线程打满、队列堆积、任务被拒绝，那是池子不够；
            如果活跃线程不高但响应时间在涨，那是下游阻塞。扩池前要确认数据库连接的上限，
            否则连接数打满就是雪崩。线程数按核数公式定量，参照利特尔法则。
            """;
    /** 覆盖 0.8（漏 P4）：池 + 下游 + 连接。 */
    private static final String COV80 = """
            结论先说：先看活跃线程和队列有没有打满堆积，再看下游的响应时间有没有变慢；
            池子没问题就是下游阻塞，扩池前必须确认数据库连接的上限和连接数，避免雪崩。
            """;
    /** 覆盖 0.7（漏 P2）：池 + 连接 + 线程定量。注意不得含 bonus 关键词。 */
    private static final String COV70 = """
            结论先说：先看活跃线程、队列有没有打满和拒绝；
            扩池前要确认数据库连接的上限，避免雪崩；线程数按核数和公式定量。
            """;
    /** 覆盖 0.6（漏 P3、P4）：池 + 下游，长度 ≥60。不得含 P3/P4/bonus 关键词。 */
    private static final String COV60 = """
            结论先说：先看线程池的活跃线程和队列有没有堆积，有没有任务被拒绝；
            如果池子不忙但下游的响应时间在涨，那是下游阻塞，这时候扩池没有用，
            要去看下游为什么变慢。
            """;
    /** 覆盖 0.5（漏 P3、P4）：池 + 下游，中等长度。 */
    private static final String COV50 = "活跃线程很高、队列堆积是池子小；下游响应时间在涨就是下游阻塞，先看监控再动手。";
    /** 覆盖 0.4（漏 P1、P2）：连接 + 线程定量。长度保持 ≥45，避免打折。 */
    private static final String COV40 = "数据库连接要控制上限避免雪崩；线程数按核数和公式定量，先压测再上线，这是我压测环境里验证过的经验。";
    /** 覆盖 0.2（漏 P1、P2、P4）：只有连接。 */
    private static final String COV20 = "数据库连接这块要控制上限，避免雪崩。这是我在线上排查时的实际做法，踩过坑。";
    /** 长 texte 无任何关键词（覆盖 0）：答了很多但没答到点。 */
    private static final String NOKW_LONG = "我先说结论，然后展开讲讲我自己的理解，从背景、原因、做法和反思四个角度展开，最后再补充一个实际的例子来佐证我的观点。";
    /** 几乎没答（不知道）。 */
    private static final String UNKNOWN = "不知道，这块我没实际做过。";

    /* ---------- 20 组评测 ---------- */

    @Test
    void followUpEngineEvaluation20Cases() {
        /* 首答（r0） */
        check("01", "完全覆盖→提前换题", expectCov("01", FULL, 0.95, 1.01, 0, 0), 0, null, null);
        check("02", "覆盖0.8漏1→提前换题", expectCov("02", COV80, 0.75, 0.85, 1, 1), 0, null, null);
        check("03", "覆盖0.7漏1(边界)→提前换题", expectCov("03", COV70, 0.65, 0.75, 1, 1), 0, null, null);
        check("04", "覆盖0.6长答案→deep压", expectCov("04", COV60, 0.55, 0.65, 2, 2), 0, null, "deep");
        check("05", "覆盖0.5→edge换角度", expectCov("05", COV50, 0.45, 0.55, 2, 2), 0, null, "edge");
        check("06", "覆盖0.4→edge换角度", expectCov("06", COV40, 0.35, 0.45, 2, 2), 0, null, "edge");
        check("07", "覆盖0.2→hint引导", expectCov("07", COV20, 0.1, 0.3, 3, 3), 0, null, "hint");
        check("08", "覆盖0.6但太短→打折后edge", expectCov("08",
                "活跃线程很高队列堆积就是池子小，下游响应时间涨就是下游慢。", 0.4, 0.55, 2, 2), 0, null, "edge");
        check("09", "答得多但没命中→hint", expectCov("09", NOKW_LONG, 0.0, 0.12, 4, 4), 0, null, "hint");
        check("10", "不知道→给台阶hint", expectCov("10", UNKNOWN, 0.0, 0.12, 4, 4), 0, null, "hint");

        /* 追问一轮后（r1） */
        check("11", "r1覆盖0.8→提前换题", expectCov("11", COV80, 0.75, 0.85, 1, 1), 1, "deep", null);
        check("12", "r1覆盖0.6→提前换题", expectCov("12", COV60, 0.55, 0.65, 2, 2), 1, null, null);
        check("13", "r1深答后→换edge", expectCov("13", COV50, 0.45, 0.55, 2, 2), 1, "deep", "edge");
        check("14", "r1偏题拉回后仍低→hint", expectCov("14", COV20, 0.1, 0.3, 3, 3), 1, "edge", "hint");
        check("15", "r1偏题拉回后答上→deep", expectCov("15", COV50, 0.45, 0.55, 2, 2), 1, "edge", "deep");
        check("16", "r1无上轮类型→deep", expectCov("16", COV50, 0.45, 0.55, 2, 2), 1, null, "deep");
        check("17", "r1上轮hint→deep", expectCov("17", COV50, 0.45, 0.55, 2, 2), 1, "hint", "deep");

        /* 追问两轮后（r2） */
        check("18", "r2答得再好也换题", expectCov("18", FULL, 0.95, 1.01, 0, 0), 2, "edge", null);
        check("19", "r2覆盖0.5→换题", expectCov("19", COV50, 0.45, 0.55, 2, 2), 2, "edge", null);
        check("20", "r2不知道→换题收束", expectCov("20", UNKNOWN, 0.0, 0.12, 4, 4), 2, "hint", null);

        System.out.println("\n===== 追问引擎评测 20/20 =====");
        report.forEach(r -> System.out.println(r));
    }
}
