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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 面试官视角模式接口回归：开局/追问/换题/收卷全流程，
 * 以及 ownerId 边界与登录校验。
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:mocklens-iv-test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class InterviewerApiTest {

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

    private String reg() throws Exception {
        String u = "i" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        MvcResult r = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("username", u, "nickname", "面试官模式", "password", "pass123456")))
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

    private String firstPositionId(String token) throws Exception {
        MvcResult r = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/meta").header("Authorization", "Bearer " + token))
                .andExpect(status().is(200)).andReturn();
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .get("positions").get(0).get("id").asText();
    }

    private String questionTags(String token, String qid) throws Exception {
        MvcResult r = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/kb/questions/" + qid).header("Authorization", "Bearer " + token))
                .andExpect(status().is(200)).andReturn();
        JsonNode tags = json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8)).get("pointTags");
        StringBuilder sb = new StringBuilder("候选人你好，我想逐一确认：");
        for (JsonNode t : tags) sb.append(t.asText()).append("，");
        return sb.toString();
    }

    @Test
    void startReturnsQuestionAndShallowAnswer() throws Exception {
        String token = reg();
        String pid = firstPositionId(token);
        JsonNode n = postJson("/api/interviewer/start", token, body("positionId", pid, "qCount", 2), 200);
        assertTrue(n.has("sessionId") && !n.get("sessionId").asText().isBlank());
        assertEquals(2, n.get("questionCount").asInt());
        JsonNode q = n.get("question");
        assertTrue(q.has("q") && q.has("answer") && q.has("qid"));
        // 开局回答是「浅而飘」的：说明还没把考点全说完
        assertTrue(q.get("answer").asText().contains("其他的应该问题不大"));
    }

    @Test
    void askWithPointTagsDigsOutHiddenPoints() throws Exception {
        String token = reg();
        String pid = firstPositionId(token);
        JsonNode s = postJson("/api/interviewer/start", token, body("positionId", pid, "qCount", 1), 200);
        String qid = s.get("question").get("qid").asText();
        // 把该题全部考点 tag 拼成提问——隐藏考点必然被命中
        JsonNode r = postJson("/api/interviewer/" + s.get("sessionId").asText() + "/ask",
                token, body("question", questionTags(token, qid)), 200);
        assertTrue(r.get("hitNew").asInt() >= 1);
        assertTrue(r.get("reply").asText().contains("你这么一问我想起来了"));
        assertTrue(r.get("quality").asInt() > 55);
    }

    @Test
    void vagueAskHitsNothingAndGetsTip() throws Exception {
        String token = reg();
        JsonNode s = postJson("/api/interviewer/start", token, body("qCount", 1), 200);
        String sid = s.get("sessionId").asText();
        JsonNode r = postJson("/api/interviewer/" + sid + "/ask", token, body("question", "嗯……你再说说的？"), 200);
        assertEquals(0, r.get("hitNew").asInt());
        assertFalse(r.get("reply").asText().contains("我想起来了"));
        assertTrue(r.has("tip") && !r.get("tip").asText().isBlank());
        // 重复同样的问题被识别
        JsonNode r2 = postJson("/api/interviewer/" + sid + "/ask", token, body("question", "嗯……你再说说的？"), 200);
        assertTrue(r2.get("tip").asText().contains("几乎一样"));
    }

    @Test
    void crossUserSessionIsForbidden() throws Exception {
        String a = reg();
        JsonNode s = postJson("/api/interviewer/start", a, body("qCount", 1), 200);
        String sid = s.get("sessionId").asText();
        String b = reg();
        postJson("/api/interviewer/" + sid + "/ask", b, body("question", "你好"), 403);
        postJson("/api/interviewer/" + sid + "/finish", b, "{}", 403);
    }

    @Test
    void startRequiresLogin() throws Exception {
        mvc.perform(post("/api/interviewer/start")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("positionId", "be")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unknownSessionIsNotFound() throws Exception {
        String token = reg();
        postJson("/api/interviewer/nope/ask", token, body("question", "聊聊"), 404);
        postJson("/api/interviewer/nope/finish", token, "{}", 404);
    }

    @Test
    void finishScoresDigRateAndGivesAdvice() throws Exception {
        String token = reg();
        String pid = firstPositionId(token);
        JsonNode s = postJson("/api/interviewer/start", token, body("positionId", pid, "qCount", 1), 200);
        String sid = s.get("sessionId").asText();
        String qid = s.get("question").get("qid").asText();
        postJson("/api/interviewer/" + sid + "/ask", token, body("question", questionTags(token, qid)), 200);
        // 换题推进到收卷
        JsonNode nx = postJson("/api/interviewer/" + sid + "/next", token, "{}", 200);
        assertTrue(nx.get("finished").asBoolean());
        JsonNode rep = nx.get("report");
        assertTrue(rep.get("score").asInt() >= 0 && rep.get("score").asInt() <= 100);
        assertTrue(rep.has("grade") && rep.has("advice") && rep.has("questions"));
        assertEquals(100, rep.get("digRate").asInt());
        // 收卷后继续提问会被拒绝
        postJson("/api/interviewer/" + sid + "/ask", token, body("question", "再问一个"), 400);
    }
}
