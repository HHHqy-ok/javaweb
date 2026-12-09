package com.mocklens.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 面试官话术的解析与兜底。
 * 这里不联网：用假 client 模拟模型的三种典型表现（正常、带围栏、胡说）。
 */
class LlmInterviewerTest {

    private final ObjectMapper mapper = new ObjectMapper();

    /** 假模型：返回预设文本，或按需抛异常。 */
    private static final class Fake implements LlmClient {
        private final String reply;
        private final boolean available;
        private final RuntimeException boom;

        Fake(String reply) { this(reply, true, null); }

        Fake(String reply, boolean available, RuntimeException boom) {
            this.reply = reply;
            this.available = available;
            this.boom = boom;
        }

        @Override
        public boolean available() { return available; }

        @Override
        public String chat(String system, String user) {
            if (boom != null) throw boom;
            return reply;
        }
    }

    private LlmInterviewer.Ctx ctx(String type, String lastFollowup) {
        return new LlmInterviewer.Ctx(
                "后端开发工程师", "standard",
                "讲讲你做的接口压测是怎么做的？",
                "我用 JMeter 压了首页接口，QPS 大概 800，因为加了 Redis 缓存，所以数据库压力小很多。",
                List.of("压测工具", "缓存"), List.of("瓶颈定位", "降级预案"),
                0, type, lastFollowup);
    }

    @Test
    @DisplayName("标准 JSON：反应与追问都能取出来")
    void parsesPlainJson() {
        LlmInterviewer it = new LlmInterviewer(
                new Fake("{\"reaction\":\"你说 QPS 800，这个数是加了缓存之后测的。\",\"followup\":\"你怎么定位到瓶颈的？\"}"),
                mapper);

        Optional<LlmInterviewer.Talk> t = it.talk(ctx("deep", null));
        assertTrue(t.isPresent());
        assertEquals("你说 QPS 800，这个数是加了缓存之后测的。", t.get().reaction());
        assertEquals("你怎么定位到瓶颈的？", t.get().followup());
    }

    @Test
    @DisplayName("带 ```json 围栏也照样解析")
    void stripsCodeFence() {
        LlmInterviewer it = new LlmInterviewer(
                new Fake("```json\n{\"reaction\":\"缓存这块你只说了加，没说失效怎么办。\",\"followup\":\"缓存和库不一致时你怎么办？\"}\n```"),
                mapper);

        Optional<LlmInterviewer.Talk> t = it.talk(ctx("edge", null));
        assertTrue(t.isPresent());
        assertEquals("缓存这块你只说了加，没说失效怎么办。", t.get().reaction());
        assertEquals("缓存和库不一致时你怎么办？", t.get().followup());
    }

    @Test
    @DisplayName("这题不追问时，模型写什么都不采用")
    void dropsFollowupWhenTypeIsNull() {
        LlmInterviewer it = new LlmInterviewer(
                new Fake("{\"reaction\":\"行，压测这块我心里有数了。\",\"followup\":\"那你还做过别的压测吗？\"}"),
                mapper);

        LlmInterviewer.Talk t = it.talk(ctx(null, null)).orElseThrow();
        assertEquals("", t.followup(), "type 为 null 表示规则判定不追问，模型不能自作主张加问");
    }

    @Test
    @DisplayName("模型复读上一句追问时丢弃，交给模板兜底")
    void dropsRepeatedFollowup() {
        String last = "你怎么定位到瓶颈的？";
        LlmInterviewer it = new LlmInterviewer(
                new Fake("{\"reaction\":\"嗯，缓存这块我记下了。\",\"followup\":\"你怎么定位到瓶颈的？\"}"),
                mapper);

        LlmInterviewer.Talk t = it.talk(ctx("edge", last)).orElseThrow();
        assertEquals("", t.followup());
    }

    @Test
    @DisplayName("模型不吐 JSON（说了一堆废话）就不采用，走规则话术")
    void rejectsNonJson() {
        LlmInterviewer it = new LlmInterviewer(new Fake("好的，我明白了，这位候选人回答得不错。"), mapper);
        assertTrue(it.talk(ctx("deep", null)).isEmpty());
    }

    @Test
    @DisplayName("调用抛异常（超时/401）也不抛给业务层")
    void swallowsException() {
        LlmInterviewer it = new LlmInterviewer(
                new Fake(null, true, new IllegalStateException("模型接口返回 401：invalid api key")), mapper);
        assertTrue(it.talk(ctx("deep", null)).isEmpty());
    }

    @Test
    @DisplayName("没配 Key 时直接返回空，一个请求都不发")
    void skipsWhenNotAvailable() {
        LlmInterviewer it = new LlmInterviewer(new Fake("{\"reaction\":\"x\",\"followup\":\"y\"}", false, null), mapper);
        assertFalse(it.available());
        assertTrue(it.talk(ctx("deep", null)).isEmpty());
    }

    @Test
    @DisplayName("超长回复截到完整分句，不出现半句话")
    void clipsLongSentence() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 20; i++) sb.append("这句话有点长。");
        String json = "{\"reaction\":\"" + sb + "\",\"followup\":\"\"}";

        LlmInterviewer.Talk t = new LlmInterviewer(new Fake(json), mapper).talk(ctx(null, null)).orElseThrow();
        assertTrue(t.reaction().length() <= 60, "实际长度 " + t.reaction().length());
        assertTrue(t.reaction().endsWith("。"));
    }

    @Test
    @DisplayName("模型在「回应」里自己追问：只留陈述部分，一轮不出现两个问号")
    void stripsQuestionFromReaction() {
        LlmInterviewer it = new LlmInterviewer(
                new Fake("{\"reaction\":\"你压测只看了 QPS，瓶颈到底在哪你还没说？\",\"followup\":\"你怎么定位瓶颈的？\"}"),
                mapper);

        LlmInterviewer.Talk t = it.talk(ctx("deep", null)).orElseThrow();
        assertEquals("你压测只看了 QPS。", t.reaction());
        assertFalse(t.reaction().contains("？"));
    }

    @Test
    @DisplayName("「回应」整句都是问句时不采用，交给规则话术，避免只剩一句提问")
    void rejectsReactionThatIsAllQuestion() {
        LlmInterviewer it = new LlmInterviewer(
                new Fake("{\"reaction\":\"那你有观察线程数吗？\",\"followup\":\"线程池多大？\"}"),
                mapper);
        assertTrue(it.talk(ctx("deep", null)).isEmpty());
    }

    @Test
    @DisplayName("追问里出现两个问号时只保留第一个")
    void keepsOnlyFirstQuestion() {
        LlmInterviewer it = new LlmInterviewer(
                new Fake("{\"reaction\":\"连接池这块你只说了调大。\",\"followup\":\"那个 50 是怎么定的？压力下来了吗？\"}"),
                mapper);

        LlmInterviewer.Talk t = it.talk(ctx("deep", null)).orElseThrow();
        assertEquals("那个 50 是怎么定的？", t.followup());
    }
}
