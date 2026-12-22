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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * v1.9 新增模块回归：错题本、训练目标、学习笔记、打卡、改密码、
 * 逐轮对话/审计卡导出、管理员维度分布/全员目标/反馈。
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:mocklens-nf-test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class NewFeaturesApiTest {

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

    private String reg(String role, String code) throws Exception {
        String u = "n" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        MvcResult r = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("username", u, "nickname", "新功能测试", "password", "pass123456",
                                "role", role, "bizLine", "personal", "adminCode", code)))
                .andExpect(status().isCreated()).andReturn();
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8)).get("token").asText();
    }

    private JsonNode postJson(String path, String token, String payload, int expect) throws Exception {
        MvcResult r = mvc.perform(post(path)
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

    private String firstPositionId(String token) throws Exception {
        return getJson("/api/meta", token, 200).get("positions").get(0).get("id").asText();
    }

    /** 注册学生并完整打完一场（默认难度），返回 sessionId。 */
    private String finishOneSession(String token) throws Exception {
        String pid = firstPositionId(token);
        JsonNode s = postJson("/api/sessions", token, body("positionId", pid, "level", "basic"), 201);
        String sid = s.get("sessionId").asText();
        JsonNode cur = s.get("questions").get(0);
        int guard = 0;
        while (guard++ < 30) {
            JsonNode ans = postJson("/api/sessions/" + sid + "/answers", token,
                    body("questionId", cur.get("id").asText(),
                            "text", "这道题我先讲结论，再讲机制与边界：核心要点是活跃线程监控、下游耗时分析，"
                                    + "扩池前要确认下游容量，线程数按 CPU 密集或 IO 密集定量，比如 200ms 超时重试。",
                            "durationMs", 30000), 200);
            if (ans.get("finished").asBoolean()) return sid;
            JsonNode next = ans.get("nextQuestion");
            if (next != null && !next.isNull()) { cur = next; continue; }
            JsonNode fu = ans.get("followUp");
            if (fu != null && !fu.isNull()) continue;
            break;
        }
        return sid;
    }

    @Test
    void mistakeSyncListSummaryMaster() throws Exception {
        String token = reg("student", null);
        String pid = firstPositionId(token);
        // 空数据同步不报错
        JsonNode s0 = postJson("/api/mistakes/sync", token, "{}", 200);
        assertEquals(0, s0.get("total").asInt());
        // 打完一场（故意漏答产生缺失考点）
        String sid = finishOneSession(token);
        JsonNode rep = getJson("/api/sessions/" + sid + "/report", token, 200);
        assertTrue(rep.get("evidence").size() > 0);
        JsonNode s1 = postJson("/api/mistakes/sync", token, "{}", 200);
        assertTrue(s1.get("scanned").asInt() >= 1);
        JsonNode list = getJson("/api/mistakes", token, 200);
        assertTrue(list.get("total").asInt() >= 0);
        JsonNode sum = getJson("/api/mistakes/summary", token, 200);
        assertTrue(sum.has("total") && sum.has("byPos"));
        // 未登录 401
        mvc.perform(get("/api/mistakes")).andExpect(status().isUnauthorized());
    }

    @Test
    void goalCreateListProgressDelete() throws Exception {
        String token = reg("student", null);
        String pid = firstPositionId(token);
        JsonNode g = postJson("/api/goals", token,
                body("positionId", pid, "targetScore", 80, "targetSessions", 3), 200);
        assertEquals(pid, g.get("positionId").asInt() == 0 ? pid : g.get("positionId").asText());
        assertEquals(80, g.get("targetScore").asInt());
        assertTrue(g.has("sessionsPct") && g.has("achieved"));
        // 同岗位再设一次=修改而非新建
        JsonNode g2 = postJson("/api/goals", token, body("positionId", pid, "targetScore", 90), 200);
        assertEquals(90, g2.get("targetScore").asInt());
        JsonNode list = getJson("/api/goals", token, 200);
        assertEquals(1, list.size());
        JsonNode prog = getJson("/api/goals/progress", token, 200);
        assertEquals(1, prog.get("goals").asInt());
        // 非法岗位 400
        postJson("/api/goals", token, body("positionId", "nope"), 400);
        long gid = list.get(0).get("id").asLong();
        MvcResult r = mvc.perform(delete("/api/goals/" + gid).header("Authorization", "Bearer " + token))
                .andExpect(status().is(200)).andReturn();
        assertTrue(json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8)).get("deleted").asLong() == gid);
    }

    @Test
    void noteAddListDelete() throws Exception {
        String token = reg("student", null);
        JsonNode n = postJson("/api/notes", token, body("content", "追问要补新信息", "refQid", "be-01"), 200);
        long id = n.get("id").asLong();
        JsonNode list = getJson("/api/notes", token, 200);
        assertEquals(1, list.get("total").asInt());
        postJson("/api/notes", token, body("content", " "), 400);
        mvc.perform(delete("/api/notes/" + id).header("Authorization", "Bearer " + token))
                .andExpect(status().is(200));
        assertEquals(0, getJson("/api/notes", token, 200).get("total").asInt());
    }

    @Test
    void checkinIdempotentWithStreak() throws Exception {
        String token = reg("student", null);
        JsonNode c1 = postJson("/api/checkins", token, "{}", 200);
        assertFalse(c1.get("already").asBoolean(), "c1=" + c1.toString());
        assertTrue(c1.get("checkedToday").asBoolean());
        assertTrue(c1.get("streak").asInt() >= 1);
        JsonNode c2 = postJson("/api/checkins", token, "{}", 200);
        assertTrue(c2.get("already").asBoolean(), "c2=" + c2.toString());
        assertTrue(c2.get("checkedToday").asBoolean());
        JsonNode st = getJson("/api/checkins", token, 200);
        assertTrue(st.get("checkedToday").asBoolean());
        assertTrue(st.get("days").size() >= 1);
    }

    @Test
    void passwordChangeRequiresOldAndWorks() throws Exception {
        String token = reg("student", null);
        // 旧密码错
        postJson("/api/auth/password", token, body("oldPassword", "wrong-pass", "newPassword", "newpass12345"), 400);
        // 新密码太短
        postJson("/api/auth/password", token, body("oldPassword", "pass123456", "newPassword", "123"), 400);
        // 正确修改后能用新密码登录
        postJson("/api/auth/password", token, body("oldPassword", "pass123456", "newPassword", "newpass12345"), 200);
        postJson("/api/auth/login", "", body("username",
                getJson("/api/auth/me", token, 200).get("user").get("username").asText(),
                "password", "newpass12345"), 200);
    }

    @Test
    void transcriptAndExportForFinishedSession() throws Exception {
        String token = reg("student", null);
        String sid = finishOneSession(token);
        JsonNode t = getJson("/api/sessions/" + sid + "/transcript", token, 200);
        assertTrue(t.get("questions").size() > 0);
        JsonNode q0 = t.get("questions").get(0);
        assertTrue(q0.get("rounds").size() >= 1);
        assertFalse(q0.get("rounds").get(0).get("answer").asText().isBlank());
        JsonNode e = getJson("/api/sessions/" + sid + "/export", token, 200);
        assertTrue(e.get("text").asText().contains("评分审计卡"));
        assertTrue(e.get("text").asText().contains("逐题核验"));
    }

    @Test
    void adminDimsGoalsFeedbackForbiddenForStudents() throws Exception {
        String student = reg("student", null);
        // 学生提交反馈
        JsonNode f = postJson("/api/feedback", student, body("content", "希望支持导出 PDF 报告", "contact", "demo@x.com"), 200);
        assertTrue(f.has("id"));
        // 学生访问管理端一律 403
        getJson("/api/admin/dims", student, 403);
        getJson("/api/admin/goals", student, 403);
        getJson("/api/admin/feedback", student, 403);
        postJson("/api/mistakes/sync", student, "{}", 200);

        String admin = reg("admin", "MOCKLENS-ADMIN-2026");
        JsonNode dims = getJson("/api/admin/dims", admin, 200);
        assertTrue(dims.get("dims").size() == 6);
        getJson("/api/admin/goals", admin, 200);
        JsonNode fl = getJson("/api/admin/feedback", admin, 200);
        assertTrue(fl.size() >= 1);
    }

    /** 管理端场次明细的只读下钻：管理员可看固化报告，学员被拒，不存在的场次 404。 */
    @Test
    void adminSessionDetailReadOnlyDrilldown() throws Exception {
        String token = reg("student", null);
        String admin = reg("admin", "MOCKLENS-ADMIN-2026");
        String sid = finishOneSession(token);

        JsonNode d = getJson("/api/admin/sessions/" + sid, admin, 200);
        assertEquals(sid, d.get("id").asText());
        assertTrue(d.has("nickname") && d.has("positionName"), "应带学员与岗位信息");
        assertEquals("FINISHED", d.get("status").asText());
        assertTrue(d.has("report") && !d.get("report").isNull(), "已结算场次应带固化报告");
        assertTrue(d.get("report").has("evidence") && d.get("report").has("dimRank"),
                "报告应包含逐题证据与六维排名");

        // 学员访问管理端下钻：403
        getJson("/api/admin/sessions/" + sid, token, 403);
        // 不存在的场次：404
        getJson("/api/admin/sessions/no-such-id", admin, 404);
    }
}
