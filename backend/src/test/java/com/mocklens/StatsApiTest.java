package com.mocklens;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 能力成长分析接口测试：用真实服务链路造出多场已完成面试，
 * 验证总览 / 雷达 / 趋势 / 弱项四类统计的数据口径与账号隔离。
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:mocklens-stats-test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class StatsApiTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;

    private String newUser() {
        return "s" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private String register(String username) throws Exception {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("username", username);
        body.put("nickname", "统计测试");
        body.put("password", "pass123456");
        MvcResult r = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isCreated()).andReturn();
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8)).get("token").asText();
    }

    /** 完整跑一场面试：组卷 1 题 → 读取题 ID → 作答 → 结算。answer 质量逐场递增。 */
    private void finishOne(String token, String answer) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("positionId", "be");
        body.put("level", "standard");
        body.put("count", 1);
        body.put("mode", "text");
        MvcResult r = mvc.perform(post("/api/sessions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isCreated()).andReturn();
        String sid = json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8)).get("sessionId").asText();

        MvcResult det = mvc.perform(get("/api/sessions/" + sid)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn();
        JsonNode qs = json.readTree(det.getResponse().getContentAsString(StandardCharsets.UTF_8)).get("questions");
        String qid = qs.get(0).get("id").asText();

        Map<String, Object> ans = new LinkedHashMap<>();
        ans.put("questionId", qid);
        ans.put("text", answer);
        ans.put("durationMs", 60000);
        mvc.perform(post("/api/sessions/" + sid + "/answers")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(ans)))
                .andExpect(status().isOk());
        mvc.perform(post("/api/sessions/" + sid + "/finish")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    private static final String WEAK_ANSWER = "嗯，就是那个，HashMap 吧，具体的我也不太清楚，可能面试会问到。";
    private static final String GOOD_ANSWER = "结论先行：HashMap 由数组加链表加红黑树实现。原理是当链表长度达到 8 且容量不小于 64 时树化，"
            + "查询复杂度从 O(n) 降到 O(log n)；边界在于容量不足时优先扩容而非树化；代价是红黑树节点占用更多内存。"
            + "实测在十万级数据下，冲突集中时树化能把最坏查询从毫秒级压到微秒级。";

    private JsonNode getJson(String path, String token) throws Exception {
        MvcResult r = mvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn();
        // MockMvc 默认按 ISO-8859-1 解码，必须显式指定 UTF-8，否则中文断言会读到乱码
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /* ---------------- 1. 鉴权与空数据 ---------------- */

    @Test
    void 统计接口未登录应返回401() throws Exception {
        mvc.perform(get("/api/stats/overview")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/stats/radar")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/stats/trend")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/stats/weakness")).andExpect(status().isUnauthorized());
    }

    @Test
    void 新用户空数据应返回结构完整的零值() throws Exception {
        String token = register(newUser());
        JsonNode ov = getJson("/api/stats/overview", token);
        assertEquals(0, ov.get("count").asInt());
        assertEquals(0, ov.get("avgTotal").asInt());
        assertEquals(0, ov.get("activeDays").asInt());
        assertTrue(ov.get("gradeDist").isObject());

        JsonNode radar = getJson("/api/stats/radar", token);
        assertEquals(0, radar.get("count").asInt());
        assertEquals(6, radar.get("dims").size());      // 六维定义始终返回
        assertEquals(0, radar.get("ready").asInt());

        JsonNode trend = getJson("/api/stats/trend", token);
        assertEquals(0, trend.get("points").size());
        assertEquals(6, trend.get("series").size());

        JsonNode weak = getJson("/api/stats/weakness", token);
        assertEquals(0, weak.get("hotTags").size());
        assertTrue(weak.get("advice").asText().contains("数据不足"));
    }

    /* ---------------- 2. 单场数据 ---------------- */

    @Test
    void 单场面试后总览与各维度应自洽() throws Exception {
        String token = register(newUser());
        finishOne(token, GOOD_ANSWER);

        JsonNode ov = getJson("/api/stats/overview", token);
        assertEquals(1, ov.get("count").asInt());
        // 首场 == 最近场，进步幅度为 0
        assertEquals(0, ov.get("delta").asInt());
        assertEquals(ov.get("firstTotal").asInt(), ov.get("latestTotal").asInt());
        assertEquals(ov.get("bestTotal").asInt(), ov.get("latestTotal").asInt());
        assertTrue(ov.get("totalQuestions").asInt() >= 1);

        JsonNode radar = getJson("/api/stats/radar", token);
        assertEquals(1, radar.get("count").asInt());
        for (JsonNode d : radar.get("dims")) {
            assertTrue(d.get("avg").asInt() >= 0 && d.get("avg").asInt() <= 100);
            assertTrue(d.get("percent").asInt() <= 100);
        }
        JsonNode trend = getJson("/api/stats/trend", token);
        assertEquals(1, trend.get("points").size());
        assertEquals(1, trend.get("series").get("tech").size());
    }

    /* ---------------- 3. 多场趋势与弱项 ---------------- */

    @Test
    void 多场面试应产出趋势数据与弱项聚合() throws Exception {
        String token = register(newUser());
        finishOne(token, WEAK_ANSWER);   // 第一场：空泛回答
        finishOne(token, GOOD_ANSWER);   // 第二场：结构化回答
        finishOne(token, GOOD_ANSWER);   // 第三场：稳定发挥

        JsonNode ov = getJson("/api/stats/overview", token);
        assertEquals(3, ov.get("count").asInt());
        assertTrue(ov.get("bestTotal").asInt() >= ov.get("avgTotal").asInt());
        assertEquals("稳步进步", ov.get("momentum").asText());
        assertTrue(ov.get("activeDays").asInt() >= 1);
        assertTrue(ov.get("recent7").asInt() == 3);
        assertTrue(ov.get("totalTurns").asInt() >= 3);

        JsonNode trend = getJson("/api/stats/trend", token);
        assertEquals(3, trend.get("points").size());
        assertEquals(3, trend.get("series").get("depth").size());
        assertTrue(ov.get("delta").asInt() > 0, "三场从空泛到结构化的总分应提升");

        JsonNode weak = getJson("/api/stats/weakness", token);
        assertTrue(weak.get("count").asInt() == 3);
        assertTrue(weak.get("tagKinds").asInt() >= 0);
        assertTrue(weak.get("hotTags").isArray());
        for (JsonNode t : weak.get("hotTags")) {
            assertTrue(t.get("count").asInt() > 0);
            assertTrue(t.has("suggestion"));
        }
    }

    @Test
    void 趋势接口limit应夹取到合理范围() throws Exception {
        String token = register(newUser());
        finishOne(token, GOOD_ANSWER);
        // limit 传极值不应报错，且返回条数不超过实际场数
        assertEquals(1, getJson("/api/stats/trend?limit=0", token).get("points").size());
        assertEquals(1, getJson("/api/stats/trend?limit=999", token).get("points").size());
        assertEquals(1, getJson("/api/stats/trend?limit=-5", token).get("points").size());
    }

    /* ---------------- 4. 账号隔离 ---------------- */

    @Test
    void 统计接口按账号隔离不串数据() throws Exception {
        String tokenA = register(newUser());
        String tokenB = register(newUser());
        finishOne(tokenA, GOOD_ANSWER);
        finishOne(tokenA, GOOD_ANSWER);

        assertEquals(2, getJson("/api/stats/overview", tokenA).get("count").asInt());
        // B 没有跑过任何场次，统计应为空而不是看到 A 的数据
        JsonNode ovB = getJson("/api/stats/overview", tokenB);
        assertEquals(0, ovB.get("count").asInt());
        assertEquals(0, getJson("/api/stats/trend", tokenB).get("points").size());
    }
}
