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

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 业务线 + 角色 + 岗位化追问测试。
 * 覆盖：业务线元数据、岗位白名单、管理员越权 403、邀请码提权、会话记录业务线、追问岗位风格差异。
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:mocklens-biz-test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class BizRoleTest {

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
        String u = "b" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        MvcResult r = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("username", u, "nickname", "业务测试", "password", "pass123456",
                                "role", role, "bizLine", biz, "adminCode", code)))
                .andExpect(status().isCreated()).andReturn();
        JsonNode n = json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertEquals(role == null ? "student" : role, n.get("user").get("role").asText());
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

    @Test
    void metaReturnsThreeBizLines() throws Exception {
        String token = reg("student", "personal", null);
        JsonNode meta = getJson("/api/meta", token, 200);
        assertTrue(meta.has("bizLines"));
        assertEquals(3, meta.get("bizLines").size());
        JsonNode first = meta.get("bizLines").get(0);
        assertTrue(first.has("positions") && first.get("positions").size() > 0);
        assertTrue(first.has("defaultLevel") && first.has("kpi"));
    }

    @Test
    void adminNeedsValidInviteCode() throws Exception {
        // 无邀请码提权被拒
        String u = "a" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("username", u, "password", "pass123456", "role", "admin")))
                .andExpect(status().isBadRequest());
        // 正确邀请码通过
        String token = reg("admin", "enterprise", "MOCKLENS-ADMIN-2026");
        assertNotNull(token);
    }

    @Test
    void studentCannotAccessAdminOverview() throws Exception {
        String student = reg("student", "campus", null);
        getJson("/api/admin/overview", student, 403);
        getJson("/api/admin/sessions", student, 403);
    }

    @Test
    void adminOverviewHasCrossLearnerStats() throws Exception {
        String admin = reg("admin", "enterprise", "MOCKLENS-ADMIN-2026");
        JsonNode ov = getJson("/api/admin/overview", admin, 200);
        assertTrue(ov.get("userCount").asInt() >= 2);
        assertTrue(ov.has("bizDist") && ov.get("bizDist").size() >= 3);
        assertTrue(ov.has("posDist") && ov.has("avgDims") && ov.has("topLearners"));
        assertTrue(ov.has("bizLines"));
    }

    @Test
    void sessionRecordsBizLineAndRejectsForeignPosition() throws Exception {
        String token = reg("student", "campus", null);
        // campus 白名单不含 hr，应被拒
        postJson("/api/sessions", token,
                body("positionId", "hr", "count", 1, "bizLine", "campus"), 400);
        // campus 白名单含 be，应成功并记录业务线
        JsonNode s = postJson("/api/sessions", token,
                body("positionId", "be", "count", 1, "bizLine", "campus", "source", "manual"), 201);
        assertEquals("campus", s.get("bizLine").asText());
        assertEquals("manual", s.get("source").asText());
        String sid = s.get("sessionId").asText();
        JsonNode det = getJson("/api/sessions/" + sid, token, 200);
        assertEquals("campus", det.get("bizLine").asText());
    }

    @Test
    void followUpRuleTextDiffersByPosition() throws Exception {
        // 用同一段高质量回答，分别以 be / qa 岗位走规则话术，断言带上了各自的 caliber 关键词
        com.mocklens.kb.KnowledgeBaseService kb = mvcElement();
        com.mocklens.engine.ScoringEngine engine = engineElement();
        // 命中四个评分要点：先看线程池活跃线程/队列/排队指标；区分下游 RT 变慢；
        // 扩池前确认下游容量与数据库连接上限；按 CPU 密集/IO 密集定量线程数。
        String answer = "我先不看代码，先看监控里线程池的活跃线程数、队列长度和排队等待时间，"
                + "同时拉一下下游接口的响应时间和 RT 耗时，先区分是池子不够还是下游变慢。"
                + "如果要扩池，我先确认下游容量和数据库连接数的上限，别扩完把下游打满导致雪崩。"
                + "线程数我按任务类型定量：CPU 密集按核数，IO 密集用利特尔公式算，"
                + "边界情况是队列无界会堆积 OOM，所以我用有界队列加拒绝策略兜底，必要时限流降级。";
        com.mocklens.kb.Kb.Question q = kb.questions("be").get(0);
        com.mocklens.engine.Analysis a = engine.analyze(answer, q, kb.position("be").orElseThrow(), null);

        String beText = engine.followUpText(q, "deep", a, answer, kb.position("be").orElseThrow());
        String qaText = engine.followUpText(q, "deep", a, answer, kb.position("qa").orElseThrow());
        assertNotNull(beText);
        assertNotNull(qaText);
        // be 的 caliber.comm 括号里是「数据量 ×100、被攻击、线上出事」
        assertTrue(beText.contains("数据量"), "后端追问应带后端风格的压测方向：" + beText);
        // qa 的 caliber.comm 括号里是「跨角色冲突」相关
        assertTrue(qaText.contains("跨角色") || qaText.contains("开发不认"),
                "测试岗追问应带跨角色冲突风格：" + qaText);
        assertNotEquals(beText, qaText, "不同岗位的追问话术必须不同");
    }

    // 通过反射从 Spring 上下文拿不到 bean 时，这里改用构造注入的静态持有不可行；
    // 采用 @Autowired 字段由 JUnit/Spring 注入，见下方字段。
    @Autowired private com.mocklens.kb.KnowledgeBaseService kbBean;
    @Autowired private com.mocklens.engine.ScoringEngine engineBean;
    private com.mocklens.kb.KnowledgeBaseService mvcElement() { return kbBean; }
    private com.mocklens.engine.ScoringEngine engineElement() { return engineBean; }
}
