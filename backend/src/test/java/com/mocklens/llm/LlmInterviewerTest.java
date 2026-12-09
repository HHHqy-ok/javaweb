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
 * 这里不联网：用假 client 模拟模型的几种典型表现（正常、带围栏、胡说）。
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

    private LlmInterviewer.Ctx ctx(String type) {
        return new LlmInterviewer.Ctx(
                "后端开发工程师", "standard",
                "讲讲你做的接口压测是怎么做的？",
                "我用 JMeter 压了首页接口，QPS 大概 800，因为加了 Redis 缓存，所以数据库压力小很多。",
                List.of("压测工具", "缓存"), List.of("瓶颈定位", "降级预案"),
                0, type, null, List.of());
    }

    @Test
    @DisplayName("标准 JSON：整段话取出来")
    void parsesPlainJson() {
        LlmInterviewer it = new LlmInterviewer(
                new Fake("{\"say\":\"800 是加了缓存之后测的吧。那缓存没命中时，请求压到库上是什么样？\"}"),
                mapper);

        Optional<LlmInterviewer.Talk> t = it.talk(ctx("deep"));
        assertTrue(t.isPresent());
        assertEquals("800 是加了缓存之后测的吧。那缓存没命中时，请求压到库上是什么样？", t.get().say());
    }

    @Test
    @DisplayName("带 ```json 围栏也照样解析")
    void stripsCodeFence() {
        LlmInterviewer it = new LlmInterviewer(
                new Fake("```json\n{\"say\":\"缓存这块你只说了加，那失效了呢？\"}\n```"),
                mapper);

        LlmInterviewer.Talk t = it.talk(ctx("edge")).orElseThrow();
        assertEquals("缓存这块你只说了加，那失效了呢？", t.say());
    }

    @Test
    @DisplayName("模型仍按老格式回 reaction/followup 时，自动拼成一段")
    void mergesLegacyShape() {
        LlmInterviewer it = new LlmInterviewer(
                new Fake("{\"reaction\":\"行，压测这块我清楚。\",\"followup\":\"那你压过写接口吗？\"}"),
                mapper);

        LlmInterviewer.Talk t = it.talk(ctx("deep")).orElseThrow();
        assertEquals("行，压测这块我清楚。那你压过写接口吗？", t.say());
    }

    @Test
    @DisplayName("模型不吐 JSON（说了一堆废话）就不采用，走规则话术")
    void rejectsNonJson() {
        LlmInterviewer it = new LlmInterviewer(new Fake("好的，我明白了，这位候选人回答得不错。"), mapper);
        assertTrue(it.talk(ctx("deep")).isEmpty());
    }

    @Test
    @DisplayName("调用抛异常（超时/401）也不抛给业务层")
    void swallowsException() {
        LlmInterviewer it = new LlmInterviewer(
                new Fake(null, true, new IllegalStateException("模型接口返回 401：invalid api key")), mapper);
        assertTrue(it.talk(ctx("deep")).isEmpty());
    }

    @Test
    @DisplayName("没配 Key 时直接返回空，一个请求都不发")
    void skipsWhenNotAvailable() {
        LlmInterviewer it = new LlmInterviewer(new Fake("{\"say\":\"x\"}", false, null), mapper);
        assertFalse(it.available());
        assertTrue(it.talk(ctx("deep")).isEmpty());
    }

    @Test
    @DisplayName("空串 / 只有引号的返回不采用")
    void rejectsBlank() {
        assertTrue(new LlmInterviewer(new Fake("{\"say\":\"\"}"), mapper).talk(ctx("deep")).isEmpty());
        assertTrue(new LlmInterviewer(new Fake("{\"say\":\"「」\"}"), mapper).talk(ctx("deep")).isEmpty());
    }

    @Test
    @DisplayName("超长回复截到完整分句，不出现半句话")
    void clipsLongSentence() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 40; i++) sb.append("这句话有点长。");
        LlmInterviewer.Talk t = new LlmInterviewer(
                new Fake("{\"say\":\"" + sb + "\"}"), mapper).talk(ctx("deep")).orElseThrow();
        assertTrue(t.say().length() <= 120, "实际长度 " + t.say().length());
        assertTrue(t.say().endsWith("。"));
    }

    @Test
    @DisplayName("连环三问只留第一个，后面全砍掉")
    void keepsOnlyFirstQuestion() {
        LlmInterviewer it = new LlmInterviewer(
                new Fake("{\"say\":\"连接池你说调到 50 了。那 50 是怎么定的？压力下来了吗？监控看了吗？\"}"),
                mapper);

        LlmInterviewer.Talk t = it.talk(ctx("deep")).orElseThrow();
        assertEquals(1, countQuestion(t.say()), "整段只准一个问号：" + t.say());
        assertTrue(t.say().startsWith("连接池你说调到 50 了。"));
        assertTrue(t.say().endsWith("那 50 是怎么定的？"));
    }

    @Test
    @DisplayName("一句话都没有问号也算正常：允许这轮不问")
    void allowsNoQuestion() {
        LlmInterviewer it = new LlmInterviewer(
                new Fake("{\"say\":\"这个说法我认，线上确实得这么干。\"}"), mapper);
        LlmInterviewer.Talk t = it.talk(ctx(null)).orElseThrow();
        assertEquals(0, countQuestion(t.say()));
        assertEquals("", LlmInterviewer.lastQuestion(t.say()));
    }

    @Test
    @DisplayName("lastQuestion 摘出最后那句问话，供下一轮当题干")
    void extractsLastQuestion() {
        String say = "800 是加缓存之后测的吧。那缓存没命中时，请求压到库上是什么样？";
        assertEquals("那缓存没命中时，请求压到库上是什么样？", LlmInterviewer.lastQuestion(say));

        String two = "你说的我信。那 50 是怎么定的？压力下来了吗？";
        assertEquals("压力下来了吗？", LlmInterviewer.lastQuestion(two));

        assertEquals("", LlmInterviewer.lastQuestion("嗯，行。"));
        assertEquals("", LlmInterviewer.lastQuestion(null));
    }

    @Test
    @DisplayName("本题结束那一轮：模型自己编的下一题会被物理砍掉")
    void cutsInventedQuestionWhenNoFollowup() {
        LlmInterviewer it = new LlmInterviewer(
                new Fake("{\"say\":\"行，这题先到这儿。那你说说接口参数校验怎么做？\"}"), mapper);

        LlmInterviewer.Talk t = it.talk(ctx(null)).orElseThrow();
        assertEquals("行，这题先到这儿。", t.say());
        assertEquals(0, countQuestion(t.say()));
        assertFalse(t.say().contains("参数校验"), "不能凭空造题，下一题由系统出");
    }

    @Test
    @DisplayName("本题结束那一轮，模型整段都在提问就作废，交给规则话术")
    void rejectsAllQuestionWhenNoFollowup() {
        LlmInterviewer it = new LlmInterviewer(
                new Fake("{\"say\":\"那你平时怎么做参数校验？\"}"), mapper);
        assertTrue(it.talk(ctx(null)).isEmpty());
    }

    private static int countQuestion(String s) {
        int n = 0;
        for (char c : s.toCharArray()) if (c == '？' || c == '?') n++;
        return n;
    }
}
