package com.mocklens;

import com.mocklens.engine.Analysis;
import com.mocklens.engine.ScoringEngine;
import com.mocklens.kb.Kb;
import com.mocklens.kb.KnowledgeBaseService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 评分口径的回归测试：保证「答得好」与「答得空」在分数上可分。 */
@SpringBootTest
class ScoringEngineTest {

    @Autowired
    private KnowledgeBaseService kb;

    @Autowired
    private ScoringEngine engine;

    /** 对应 be-01（线程池与连接池的容量判断），要点覆盖齐全。 */
    private static final String GOOD = """
            结论先说：先看线程池的活跃线程、队列长度和等待时间，再判断是池子小还是下游慢。
            如果活跃线程已经打满、队列在堆积、还有任务被拒绝，那是池子不够；
            如果活跃线程不高但响应时间在涨，那是下游阻塞，扩池只会把压力转给数据库。
            线程数按任务类型定：CPU 密集大概是核数加一，IO 密集按目标 QPS 乘以平均 RT 估算，
            这条公式是利特尔法则的近似。
            扩池之前必须确认下游的连接数上限，否则数据库连接被打满就是雪崩。
            代价是上下文切换变多，所以我会压测验证一遍，并保留一键回滚。
            """;

    private static final String WEAK = "就是线程开少了，多加几个线程应该就好了。";

    @Test
    void 知识库应加载完整() {
        assertEquals(10, kb.positions().size(), "岗位模型应为 10 个");
        assertEquals(300, kb.data().questions().size(), "题库应为 300 道（每岗位 30 道）");
        assertEquals(300, kb.data().units().size(), "知识单元应与题目一一对应");

        // 换问法：同一考点多种切入角度，总问法数应明显多于题目数；
        // 且同一场次内必须稳定（刷新不换题），不同场次允许换说法
        int asks = kb.data().questions().stream().mapToInt(q -> q.asks().size()).sum();
        assertTrue(asks >= 500, "总问法数应不少于 500，实际 " + asks);
        for (Kb.Question q : kb.data().questions()) {
            assertEquals(q.askFor("s-abc"), q.askFor("s-abc"), q.id() + " 同一场次问法应稳定");
            assertTrue(q.asks().contains(q.askFor("s-abc")), q.id() + " 抽中的问法必须来自题库");
        }

        // 每个岗位的 8 类题型必须齐全，否则组卷轮转会漏题型；
        // 题量按招聘市场配比，不要求每类各一道，但总量与单题型数量要有上下限
        List<String> cats = List.copyOf(kb.cats().keySet());
        assertEquals(8, cats.size(), "题型应为 8 类");
        for (Kb.Position p : kb.positions()) {
            Map<String, Integer> cnt = new java.util.HashMap<>();
            for (Kb.Question q : kb.questions(p.id())) cnt.merge(q.cat(), 1, Integer::sum);
            assertEquals(new TreeSet<>(cats), new TreeSet<>(cnt.keySet()), p.id() + " 的题型不齐");
            int total = cnt.values().stream().mapToInt(Integer::intValue).sum();
            assertTrue(total >= 12, p.id() + " 题量过少：" + total);
            assertTrue(total <= 32, p.id() + " 题量过多：" + total);
            for (Map.Entry<String, Integer> e : cnt.entrySet()) {
                assertTrue(e.getValue() <= 6, p.id() + "/" + e.getKey() + " 单题型超过 6 道");
            }
        }

        // 技术岗招聘量大、考得深，题量不低于职能岗（题库扩容后各岗位均衡配齐 30 题）
        assertTrue(kb.questions("be").size() >= kb.questions("hr").size(),
                "技术岗题量应不低于职能岗");

        // 每道题的 ref 都要能找到知识单元，否则报告里的「去知识库看」会落空
        for (Kb.Question q : kb.data().questions()) {
            assertTrue(kb.unit(q.ref()).isPresent(), q.id() + " 的 ref 找不到知识单元");
        }
    }

    @Test
    void 完整回答应显著高于空泛回答() {
        Kb.Question q = kb.question("be-01").orElseThrow();
        Kb.Position pos = kb.position("be").orElseThrow();

        Analysis good = engine.analyze(GOOD, q, pos, 220);
        Analysis weak = engine.analyze(WEAK, q, pos, null);

        assertNotNull(good.quote());
        assertTrue(good.cov() > 0.7, "完整回答覆盖率应大于 0.7，实际 " + good.cov());
        assertTrue(good.depth() > weak.depth(), "完整回答深度分应更高");
        assertTrue(good.logic() > weak.logic(), "完整回答逻辑分应更高");
        assertTrue(good.tech() >= 70, "完整回答专业分应达标");
        assertTrue(weak.tech() < 40, "空泛回答专业分应偏低");
    }

    @Test
    void 追问阈值应符合设计() {
        Kb.Question q = kb.question("be-01").orElseThrow();
        Kb.Position pos = kb.position("be").orElseThrow();
        Analysis good = engine.analyze(GOOD, q, pos, null);

        // 高分提前换题：首答覆盖率高且几乎没有漏点，直接收题，不再硬凑两轮追问
        assertNull(engine.decide(good, 0, null), "高分首答应提前换题");
        // 中低覆盖回答仍按规则追问
        Analysis mid = engine.analyze("我先看了一下日志，大概是缓存的问题吧。", q, pos, null);
        assertNotNull(engine.decide(mid, 0, null), "中等回答仍应被追问");
        // 无论什么档位，最多两轮追问后必须换题
        assertNull(engine.decide(good, 2, "deep"));
    }

    /**
     * 只答「不知道」时，第一轮必须给一次引导，不能直接换题。
     * 原来的实现一上来就判本题结束，于是连着几题面试官都只说「行，这题就到这儿」，
     * 用户看到的就是"每题回答都一样"。
     */
    @Test
    void 说不知道时先引导一次再收尾() {
        Kb.Question q = kb.question("be-02").orElseThrow();
        Kb.Position pos = kb.position("be").orElseThrow();
        Analysis none = engine.analyze("不知道", q, pos, null);

        assertEquals("hint", engine.decide(none, 0, null), "第一轮不能跳过，要给个台阶再问一次");
        assertNull(engine.decide(none, 1, "hint"), "引导过一次还是不会，才收尾换题");
    }

    /** 同一道题的第二轮追问不能与第一轮同档，否则用户会听到同一句话被问两遍。 */    @Test
    void 两轮追问不应重复() {
        Kb.Question q = kb.question("be-02").orElseThrow();
        Kb.Position pos = kb.position("be").orElseThrow();
        Analysis weak = engine.analyze("我先看了一下日志，大概是缓存的问题吧。", q, pos, null);
        String first = engine.decide(weak, 0, null);
        String second = engine.decide(weak, 1, first);
        assertNotNull(first);
        assertNotNull(second);
        assertNotEquals(first, second, "第二轮追问档位不能和第一轮相同");
    }

    /** 追问不能预设用户没说过的立场（「你说要扩池——」），也不能拿废话关键词当引用。 */
    @Test
    void 追问应基于用户原话或未覆盖要点() {
        Kb.Question q = kb.question("be-01").orElseThrow();
        Kb.Position pos = kb.position("be").orElseThrow();
        String answer = "我一般先看看监控，然后再决定怎么处理。";
        Analysis weak = engine.analyze(answer, q, pos, null);
        String text = engine.followUpText(q, "hint", weak, answer);
        assertFalse(text.contains("你提到「"), "不应再出现「你提到「X」」这种机械引用：" + text);
        assertFalse(text.contains("你说要扩池"), "用户没提扩池，不能替他说：「" + text + "」");
        assertTrue(text.contains("先停一下"), "追问本体应保留：" + text);
    }

    /** 用户真说过这个立场时，可以保留「你说X——」这个前提，读起来才像顺着说。 */
    @Test
    void 用户说过则保留追问前提() {
        Kb.Question q = kb.question("be-01").orElseThrow();
        Kb.Position pos = kb.position("be").orElseThrow();
        String answer = "我会先把线程池扩了，从二十调到两百，先扛住这波流量再说。";
        Analysis a = engine.analyze(answer, q, pos, null);
        String text = engine.followUpText(q, "hint", a, answer);
        assertTrue(text.contains("你说要扩池"), "用户确实说了扩池，前提应保留：" + text);
    }

    /** 新增题型也必须有评分要点，且不能出现引擎永远不会命中的单字关键词。 */
    @Test
    void 每个题型都应有可评分的要点() {
        for (Kb.Question q : kb.data().questions()) {
            assertTrue(q.points() != null && !q.points().isEmpty(), q.id() + " 没有评分要点");
            for (Kb.Point p : q.points()) {
                assertTrue(p.w() > 0, q.id() + " 权重非法");
                assertTrue(p.kw() != null && !p.kw().isEmpty(), q.id() + " 没有关键词");
                for (String k : p.kw()) {
                    boolean singleCn = k.length() == 1 && k.matches("[\\u4e00-\\u9fa5]");
                    assertTrue(!singleCn, q.id() + " 使用了单字关键词：" + k);
                }
            }
        }
    }

    /** 岗位能力权重之和应为 1，否则总分会被放大或缩小。 */
    @Test
    void 岗位权重之和应为1() {
        for (Kb.Position p : kb.positions()) {
            Map<String, Double> w = p.weight();
            double sum = w.values().stream().mapToDouble(Double::doubleValue).sum();
            assertEquals(1.0, sum, 0.001, p.id() + " 的权重之和应为 1，实际 " + sum);
        }
    }
}
