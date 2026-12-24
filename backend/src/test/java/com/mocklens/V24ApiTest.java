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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * v2.4 回归：账号删除（级联清理）、学员漏洞视图、专项盘问（focusTag）、
 * 追问提示升级、预测文案的 R² 口径。
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:mocklens-v24-test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class V24ApiTest {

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

    private String reg(String role) throws Exception {
        String u = "v24" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        MvcResult r = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("username", u, "nickname", "v24测试", "password", "pass123456",
                                "role", role, "bizLine", "personal",
                                "adminCode", "admin".equals(role) ? "MOCKLENS-ADMIN-2026" : "")))
                .andExpect(status().isCreated()).andReturn();
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8)).get("token").asText();
    }

    private String usernameOf(String token) throws Exception {
        return getJson("/api/auth/me", token, 200).get("user").get("username").asText();
    }

    private String uidOf(String token) throws Exception {
        return getJson("/api/auth/me", token, 200).get("user").get("id").asText();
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

    private JsonNode deleteJson(String path, String token, int expect) throws Exception {
        MvcResult r = mvc.perform(delete(path).header("Authorization", "Bearer " + token))
                .andExpect(status().is(expect)).andReturn();
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    void deleteUserCascades() throws Exception {
        String admin = reg("admin");
        String stu = reg("student");
        String stuUid = uidOf(stu);
        String stuName = usernameOf(stu);

        // 学员先跑一场（开考+作答），才有场次可级联清理
        JsonNode started = postJson("/api/sessions", stu,
                body("positionId", "be", "level", "standard", "qCount", 1, "mode", "text",
                        "bizLine", "personal", "source", "manual"), 201);
        String sid = started.get("sessionId").asText();
        postJson("/api/sessions/" + sid + "/answers", stu,
                body("questionId", started.get("questions").get(0).get("id").asText(),
                        "text", "先看池子的实时指标再动手，区分池子不够和下游变慢。"), 200);

        // 自己删自己 / 删管理员：拒绝
        deleteJson("/api/admin/users/" + stuUid, stu, 403);
        // 学员先取自己的 id 再被 admin 删，验证主链路
        JsonNode deleted = deleteJson("/api/admin/users/" + stuUid, admin, 200);
        assertEquals(stuName, deleted.get("username").asText());
        assertTrue(deleted.get("removedSessions").asInt() >= 1);

        // 令牌立即失效：me 接口 401；再次删除 404
        getJson("/api/auth/me", stu, 401);
        deleteJson("/api/admin/users/" + stuUid, admin, 404);

        // 管理端总览里不再出现该学员
        JsonNode users = getJson("/api/admin/users", admin, 200);
        boolean stillThere = false;
        for (JsonNode u : users.get("items")) {
            if (stuName.equals(u.get("username").asText())) stillThere = true;
        }
        assertFalse(stillThere);
    }

    @Test
    void userLoopholesViewStructure() throws Exception {
        String admin = reg("admin");
        String stu = reg("student");
        JsonNode view = getJson("/api/admin/users/" + uidOf(stu) + "/loopholes", admin, 200);
        assertEquals(usernameOf(stu), view.get("user").asText());
        assertEquals(0, view.get("total").asInt());
        assertNotNull(view.get("items"));
        // 学员访问管理端漏洞视图：403
        getJson("/api/admin/users/" + uidOf(admin) + "/loopholes", stu, 403);
    }

    @Test
    void focusTagDrill() throws Exception {
        String stu = reg("student");
        // be-28 的隐藏考点「先进与否取决于团队与业务阶段」
        JsonNode start = postJson("/api/interviewer/start", stu,
                body("positionId", "be", "qCount", 3,
                        "focusTag", "先进与否取决于团队与业务阶段"), 200);
        assertTrue(start.get("intro").asText().contains("专项盘问"));
        assertEquals("先进与否取决于团队与业务阶段", start.get("focusTag").asText());
        assertTrue(start.get("question").get("hiddenCount").asInt() >= 1);

        String iv = start.get("sessionId").asText();
        // 无关问题不命中
        JsonNode miss = postJson("/api/interviewer/" + iv + "/ask", stu,
                body("question", "今天天气不错，聊聊别的吧。"), 200);
        assertEquals(0, miss.get("hitNew").asInt());
        // 关键词命中：团队 / 规模 / 阶段
        JsonNode hit = postJson("/api/interviewer/" + iv + "/ask", stu,
                body("question", "什么团队规模、什么业务阶段才适合拆微服务？"), 200);
        assertTrue(hit.get("hitNew").asInt() >= 1, "专项盘问的锁定考点应可被关键词挖出");
        assertEquals("先进与否取决于团队与业务阶段", hit.get("hitTags").get(0).asText());

        // 不存在的考点：400
        postJson("/api/interviewer/start", stu,
                body("positionId", "be", "focusTag", "不存在的考点XYZ"), 400);

        // 收卷报告带 focusTag 标注
        JsonNode rep = postJson("/api/interviewer/" + iv + "/finish", stu, "{}", 200);
        assertEquals("先进与否取决于团队与业务阶段", rep.get("focusTag").asText());
    }

    @Test
    void tipEscalatesAfterRepeatedMisses() throws Exception {
        String stu = reg("student");
        JsonNode start = postJson("/api/interviewer/start", stu,
                body("positionId", "be", "qCount", 3), 200);
        String iv = start.get("sessionId").asText();
        String generic = "这题你怎么评价？说说看。";
        postJson("/api/interviewer/" + iv + "/ask", stu, body("question", generic), 200);
        postJson("/api/interviewer/" + iv + "/ask", stu, body("question", generic + "为什么？"), 200);
        JsonNode third = postJson("/api/interviewer/" + iv + "/ask", stu,
                body("question", generic + "再说说？"), 200);
        assertEquals(0, third.get("hitNew").asInt());
        // 连续三问没收获：tip 升级为「连续 N 问 + 方向性提示」
        assertTrue(third.get("tip").asText().contains("连续"),
                "第三次未命中应给出升级提示，实际：" + third.get("tip").asText());
        assertTrue(third.get("tip").asText().contains("换个打法"));
    }
}
