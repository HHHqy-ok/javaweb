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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * v2.0 管理端治理回归：反馈处理闭环、账号停用/重置密码、审计日志、
 * 目标督办提醒、CSV 导出。同时覆盖停用账号的登录与令牌失效。
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:mocklens-gov-test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class AdminGovernanceApiTest {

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

    /** 注册并直接返回 token。 */
    private String reg(String role, String code) throws Exception {
        String u = "g" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        MvcResult r = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("username", u, "nickname", "治理测试", "password", "pass123456",
                                "role", role, "bizLine", "personal", "adminCode", code)))
                .andExpect(status().isCreated()).andReturn();
        JsonNode n = json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
        return n.get("token").asText();
    }

    private JsonNode putJson(String path, String token, String payload, int expect) throws Exception {
        MvcResult r = mvc.perform(put(path)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().is(expect)).andReturn();
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode getJson(String path, String token, int expect) throws Exception {
        MvcResult r = mvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andExpect(status().is(expect)).andReturn();
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String login(String username, String password, int expect) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("username", username, "password", password)))
                .andExpect(status().is(expect)).andReturn();
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    /** 注册学员并返回 [token, username]。 */
    private String[] student() throws Exception {
        String token = reg("student", "");
        String username = getJson("/api/auth/me", token, 200).get("user").get("username").asText();
        return new String[]{token, username};
    }

    @Test
    void feedbackClosedLoopHandleAndMine() throws Exception {
        String[] stu = student();
        String admin = reg("admin", "MOCKLENS-ADMIN-2026");

        // 学员提交反馈 → 提交记录对本人可见
        MvcResult r = mvc.perform(post("/api/feedback")
                        .header("Authorization", "Bearer " + stu[0])
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("content", "希望报告页能导出 PDF", "contact", "stu@test.com")))
                .andExpect(status().isOk()).andReturn();
        JsonNode mine0 = getJson("/api/feedback/mine", stu[0], 200);
        assertEquals(1, mine0.size());
        assertEquals("WAITING", mine0.get(0).get("status").asText());
        long fid = mine0.get(0).get("id").asLong();

        // 学员不能处理反馈；管理员处理
        putJson("/api/admin/feedback/" + fid, stu[0], body("status", "DONE", "reply", "下版本支持"), 403);
        JsonNode done = putJson("/api/admin/feedback/" + fid, admin,
                body("status", "DONE", "reply", "已排期，下版本支持导出"), 200);
        assertEquals("DONE", done.get("status").asText());
        assertNotNull(done.get("reply").asText());

        // 学员看到处理结果；审计日志记录 FEEDBACK_HANDLE
        JsonNode mine1 = getJson("/api/feedback/mine", stu[0], 200);
        assertEquals("DONE", mine1.get(0).get("status").asText());
        assertTrue(mine1.get(0).get("reply").asText().contains("排期"));
        assertTrue(auditHas(admin, "FEEDBACK_HANDLE"));
    }

    @Test
    void userDisableAndResetPassword() throws Exception {
        String[] stu = student();
        String admin = reg("admin", "MOCKLENS-ADMIN-2026");

        // 找到学员 id
        JsonNode users = getJson("/api/admin/users", admin, 200);
        String sid = null;
        for (JsonNode u : users.get("items")) {
            if (u.get("username").asText().equals(stu[1])) sid = u.get("id").asText();
        }
        assertNotNull(sid);

        // 停用后：登录 403、旧令牌 403
        JsonNode off = putJson("/api/admin/users/" + sid + "/status", admin, body("enabled", false), 200);
        assertFalse(off.get("enabled").asBoolean());
        assertTrue(login(stu[1], "pass123456", 403).contains("停用"));
        MvcResult blocked = mvc.perform(get("/api/meta")
                        .header("Authorization", "Bearer " + stu[0]))
                .andExpect(status().isForbidden()).andReturn();
        assertTrue(blocked.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("停用"));

        // 不能停用自己 / 管理员
        String adminId = null;
        for (JsonNode u : users.get("items")) {
            if ("admin".equals(u.get("role").asText())) adminId = u.get("id").asText();
        }
        String admin2 = reg("admin", "MOCKLENS-ADMIN-2026");
        putJson("/api/admin/users/" + adminId + "/status", admin2, body("enabled", false), 400);

        // 重新启用 → 登录恢复
        putJson("/api/admin/users/" + sid + "/status", admin, body("enabled", true), 200);
        login(stu[1], "pass123456", 200);

        // 重置密码：临时密码可登录，旧密码失效
        JsonNode rst = putJson("/api/admin/users/" + sid + "/password", admin, "{}", 200);
        String tmp = rst.get("tempPassword").asText();
        assertTrue(tmp.length() >= 8);
        login(stu[1], "pass123456", 401);
        login(stu[1], tmp, 200);
        assertTrue(auditHas(admin, "USER_DISABLE"));
        assertTrue(auditHas(admin, "USER_RESET_PWD"));
    }

    @Test
    void goalRemindVisibleToStudent() throws Exception {
        String[] stu = student();
        String admin = reg("admin", "MOCKLENS-ADMIN-2026");
        String pid = getJson("/api/meta", stu[0], 200).get("positions").get(0).get("id").asText();

        mvc.perform(post("/api/goals").header("Authorization", "Bearer " + stu[0])
                .contentType(MediaType.APPLICATION_JSON)
                .content(body("positionId", pid, "targetScore", 85, "targetSessions", 5)))
                .andExpect(status().isOk()).andReturn();
        JsonNode goals = getJson("/api/goals", stu[0], 200);
        assertEquals(1, goals.size());
        long gid = goals.get(0).get("id").asLong();

        // 管理员下发督办提醒 → 学员目标视图带提醒
        putJson("/api/admin/goals/" + gid + "/remind", admin,
                body("message", "本周至少完成 2 场，目标进度落后了"), 200);
        JsonNode after = getJson("/api/goals", stu[0], 200);
        assertTrue(after.get(0).get("remindMsg").asText().contains("2 场"));
        assertNotNull(after.get(0).get("remindAt").asLong());

        // 学员无权下发；空消息拒绝
        putJson("/api/admin/goals/" + gid + "/remind", stu[0], body("message", "x"), 403);
        putJson("/api/admin/goals/" + gid + "/remind", admin, body("message", "  "), 400);
    }

    @Test
    void auditAndCsvExports() throws Exception {
        String admin = reg("admin", "MOCKLENS-ADMIN-2026");
        String[] stu = student();

        // 产生一条审计：CSV 导出本身会记录
        MvcResult csv = mvc.perform(get("/api/admin/sessions.csv")
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andReturn();
        byte[] bytes = csv.getResponse().getContentAsByteArray();
        // UTF-8 BOM + 表头
        assertEquals((byte) 0xEF, bytes[0]);
        assertTrue(new String(bytes, StandardCharsets.UTF_8).contains("学员,岗位,业务线"));
        assertTrue(csv.getResponse().getHeader("Content-Disposition").contains("sessions.csv"));

        MvcResult csvU = mvc.perform(get("/api/admin/users.csv")
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andReturn();
        assertTrue(new String(csvU.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8)
                .contains("账号,昵称,角色"));

        // 学员无权导出/看审计
        mvc.perform(get("/api/admin/sessions.csv").header("Authorization", "Bearer " + stu[0]))
                .andExpect(status().isForbidden());
        getJson("/api/admin/audit", stu[0], 403);

        // 审计流水包含 CSV_EXPORT
        JsonNode audit = getJson("/api/admin/audit", admin, 200);
        assertTrue(audit.size() >= 2);
        boolean found = false;
        for (JsonNode a : audit) {
            if ("CSV_EXPORT".equals(a.get("action").asText())) found = true;
        }
        assertTrue(found);
    }

    /** 管理员审计流水中是否出现过某动作。 */
    private boolean auditHas(String adminToken, String action) throws Exception {
        JsonNode audit = getJson("/api/admin/audit", adminToken, 200);
        for (JsonNode a : audit) {
            if (action.equals(a.get("action").asText())) return true;
        }
        return false;
    }
}
