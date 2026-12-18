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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 选岗决策接口测试：验证岗位适配度排行与下一场训练计划。
 * 覆盖空数据零值、真实数据口径、业务线白名单过滤、账号隔离与未登录拦截。
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:mocklens-advice-test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class AdviceApiTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;

    private String newUser() {
        return "a" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private String register(String username) throws Exception {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("username", username);
        body.put("nickname", "选岗测试");
        body.put("password", "pass123456");
        MvcResult r = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isCreated()).andReturn();
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8)).get("token").asText();
    }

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
        String qid = json.readTree(det.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .get("questions").get(0).get("id").asText();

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

    private static final String GOOD_ANSWER = "结论先行：HashMap 由数组加链表加红黑树实现。原理是当链表长度达到 8 且容量不小于 64 时树化，"
            + "查询复杂度从 O(n) 降到 O(log n)；边界在于容量不足时优先扩容而非树化；代价是红黑树节点占用更多内存。"
            + "实测在十万级数据下，冲突集中时树化能把最坏查询从毫秒级压到微秒级。";

    private JsonNode getJson(String path, String token) throws Exception {
        MvcResult r = mvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /* ============================================================ */

    @Test
    void unauthenticatedAreBlocked() throws Exception {
        mvc.perform(get("/api/advice/positions")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/advice/next")).andExpect(status().isUnauthorized());
    }

    @Test
    void positionsOnEmptyDataReturnsFullZeroStructure() throws Exception {
        String token = register(newUser());
        JsonNode p = getJson("/api/advice/positions", token);
        assertEquals("all", p.get("biz").asText());
        assertEquals(0, p.get("sessions").asInt());
        assertTrue(p.get("positions").isArray());
        assertFalse(p.get("positions").isEmpty());
        for (JsonNode item : p.get("positions")) {
            assertEquals(0, item.get("times").asInt());
            assertEquals("未练习", item.get("level").asText());
            assertTrue(item.has("fit"));
            assertTrue(item.has("reason"));
        }
        // 排行应按 fit 降序
        int prev = Integer.MAX_VALUE;
        for (JsonNode item : p.get("positions")) {
            int fit = item.get("fit").asInt();
            assertTrue(fit <= prev, "排行应按适配度降序");
            prev = fit;
        }
    }

    @Test
    void nextOnEmptyDataReturnsExecutablePlan() throws Exception {
        String token = register(newUser());
        JsonNode n = getJson("/api/advice/next", token);
        assertTrue(n.get("empty").asBoolean());
        assertNotNull(n.get("positionId"));
        assertTrue(n.has("level"));
        assertTrue(n.has("count"));
        assertTrue(n.get("count").asInt() >= 1 && n.get("count").asInt() <= 10);
        assertTrue(n.get("focusDims").isArray());
        assertTrue(n.has("followStyle"));
        assertTrue(n.has("why"));
        assertEquals("manual", n.get("source").asText());
    }

    @Test
    void positionsAndNextReflectRealSessions() throws Exception {
        String token = register(newUser());
        finishOne(token, GOOD_ANSWER);
        finishOne(token, GOOD_ANSWER);

        JsonNode p = getJson("/api/advice/positions", token);
        assertEquals(2, p.get("sessions").asInt());
        JsonNode be = null;
        for (JsonNode item : p.get("positions")) {
            if ("be".equals(item.get("id").asText())) be = item;
        }
        assertNotNull(be, "练过的后端岗应出现在排行里");
        assertEquals(2, be.get("times").asInt());
        assertTrue(be.get("fit").asInt() > 0, "有成绩后适配度应大于 0");
        assertFalse("未练习".equals(be.get("level").asText()));

        JsonNode n = getJson("/api/advice/next", token);
        assertFalse(n.get("empty").asBoolean());
        assertTrue(n.get("focusDims").size() >= 1);
        assertFalse(n.get("followStyle").asText().isBlank(), "岗位化追问风格提示不应为空");
    }

    @Test
    void bizFilterHonorsWhitelist() throws Exception {
        String token = register(newUser());
        // campus 白名单：be/fe/qa/ai/da/pm/ui，不含 op/mk/hr
        JsonNode campus = getJson("/api/advice/positions?biz=campus", token);
        assertEquals("campus", campus.get("biz").asText());
        for (JsonNode item : campus.get("positions")) {
            String id = item.get("id").asText();
            assertTrue(java.util.List.of("be", "fe", "qa", "ai", "da", "pm", "ui").contains(id),
                    "campus 不应出现白名单外岗位：" + id);
        }

        JsonNode next = getJson("/api/advice/next?biz=enterprise", token);
        assertEquals("enterprise", next.get("biz").asText());
        assertEquals("pressure", next.get("level").asText(), "企业招聘默认强度为 pressure");
    }

    @Test
    void accountsAreIsolated() throws Exception {
        String a = register(newUser());
        String b = register(newUser());
        finishOne(a, GOOD_ANSWER);   // 只有 a 有成绩

        JsonNode pa = getJson("/api/advice/positions", a);
        JsonNode pb = getJson("/api/advice/positions", b);
        assertEquals(1, pa.get("sessions").asInt());
        assertEquals(0, pb.get("sessions").asInt(), "B 不应看到 A 的场次");
    }
}
