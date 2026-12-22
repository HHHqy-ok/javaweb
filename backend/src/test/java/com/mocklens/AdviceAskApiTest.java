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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 选岗追问 / 用户资料 / 管理员用户列表 / 登录防爆破 的接口回归。
 * 覆盖今天新增的四个接口面：/api/advice/ask、/api/auth/profile、/api/admin/users、登录锁定。
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:mocklens-ask-test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class AdviceAskApiTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;

    private String body(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m.isEmpty() ? "{}" : toJson(m);
    }

    private String toJson(Object o) {
        try { return json.writeValueAsString(o); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    private String reg(String role, String biz, String code) throws Exception {
        String u = "a" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        MvcResult r = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("username", u, "nickname", "追问测试", "password", "pass123456",
                                "role", role, "bizLine", biz, "adminCode", code)))
                .andExpect(status().isCreated()).andReturn();
        JsonNode n = json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
        return n.get("token").asText();
    }

    private JsonNode getJson(String path, String token, int expect) throws Exception {
        MvcResult r = mvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andExpect(status().is(expect)).andReturn();
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode postJson(String path, String token, String payload, int expect) throws Exception {
        MvcResult r = mvc.perform(post(path)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().is(expect)).andReturn();
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String firstPositionId(String token) throws Exception {
        JsonNode meta = getJson("/api/meta", token, 200);
        return meta.get("positions").get(0).get("id").asText();
    }

    @Test
    void askWithPositionReturnsAnswerAndFacts() throws Exception {
        String token = reg("student", "personal", null);
        String pid = firstPositionId(token);
        JsonNode n = postJson("/api/advice/ask", token,
                body("positionId", pid, "question", "这个岗位看重什么？我现在该怎么准备？"), 200);
        assertTrue(n.has("answer") && !n.get("answer").asText().isBlank());
        assertTrue(n.has("source"));
        assertTrue("ai".equals(n.get("source").asText()) || "kb".equals(n.get("source").asText()));
        assertEquals(pid, n.get("positionId").asText());
        assertEquals(0, n.get("times").asInt());
        assertTrue(n.has("focusDims"));
    }

    @Test
    void askWithoutPositionGivesCrossPositionAdvice() throws Exception {
        String token = reg("student", "personal", null);
        JsonNode n = postJson("/api/advice/ask", token,
                body("question", "哪个岗位更适合我？"), 200);
        assertTrue(n.has("candidates"));
        assertTrue(n.get("candidates").size() > 0 && n.get("candidates").size() <= 3);
        assertTrue(n.has("answer") && !n.get("answer").asText().isBlank());
    }

    @Test
    void askValidatesInput() throws Exception {
        String token = reg("student", "personal", null);
        // 空问题
        postJson("/api/advice/ask", token, body("question", "  "), 400);
        // 未知岗位
        postJson("/api/advice/ask", token, body("positionId", "nope", "question", "这个岗怎么样？"), 400);
    }

    @Test
    void askRequiresLogin() throws Exception {
        mvc.perform(post("/api/advice/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("question", "选岗建议")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void profileUpdateChangesNicknameAndBizLine() throws Exception {
        String token = reg("student", "personal", null);
        JsonNode n = postJson("/api/auth/profile", token,
                body("nickname", "新昵称", "bizLine", "campus"), 200);
        assertEquals("新昵称", n.get("nickname").asText());
        assertEquals("campus", n.get("bizLine").asText());
        // 非法业务线被拒
        postJson("/api/auth/profile", token, body("bizLine", "mars"), 400);
    }

    @Test
    void adminUsersListsAccountsAndStudentsAreForbidden() throws Exception {
        String student = reg("student", "personal", null);
        getJson("/api/admin/users", student, 403);

        String admin = reg("admin", "enterprise", "MOCKLENS-ADMIN-2026");
        JsonNode n = getJson("/api/admin/users", admin, 200);
        assertTrue(n.has("items") && n.get("items").size() > 0);
        JsonNode first = n.get("items").get(0);
        assertTrue(first.has("username") && first.has("role") && first.has("bizLine"));
        assertTrue(first.has("sessionCount") && first.has("avg"));
    }

    @Test
    void loginLocksAfterFiveFailures() throws Exception {
        String u = "L" + UUID.randomUUID().toString().replace("-", "").substring(0, 11);
        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("username", u, "password", "pass123456")))
                .andExpect(status().isCreated());

        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body("username", u, "password", "wrong-pass")))
                    .andExpect(status().isUnauthorized());
        }
        // 第 6 次：即使密码正确也 429，锁定期内不放行
        JsonNode n = postJson("/api/auth/login", "", body("username", u, "password", "pass123456"), 429);
        assertFalse(n.get("message").asText().isBlank());
    }
}
