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

    /* ---------------- v2.2 互证 ---------------- */

    /** 走真实链路完成一场常规面试（差答案，保证报告里有缺失考点）。 */
    private void finishNormalWeak(String token) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("positionId", "be");
        body.put("level", "standard");
        body.put("count", 1);
        body.put("mode", "text");
        MvcResult r = mvc.perform(post("/api/sessions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(toJson(body)))
                .andExpect(status().isCreated()).andReturn();
        String sid = json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8)).get("sessionId").asText();
        MvcResult det = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/sessions/" + sid).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn();
        String qid = json.readTree(det.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .get("questions").get(0).get("id").asText();
        Map<String, Object> ans = new LinkedHashMap<>();
        ans.put("questionId", qid);
        ans.put("text", "嗯，就是那个，随便调一下参数吧，具体的我也不太清楚，可能重启就好了。");
        ans.put("durationMs", 60000);
        mvc.perform(post("/api/sessions/" + sid + "/answers")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(toJson(ans)))
                .andExpect(status().isOk());
        mvc.perform(post("/api/sessions/" + sid + "/finish")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void 没有常规面试历史时互证降级为提示() throws Exception {
        String token = reg();
        JsonNode s = postJson("/api/interviewer/start", token, body("qCount", 1), 200);
        assertFalse(s.get("selfFocus").get("enough").asBoolean());
        assertTrue(s.get("selfFocus").get("hint").asText().contains("先完成一场模拟面试"));

        JsonNode nx = postJson("/api/interviewer/" + s.get("sessionId").asText() + "/next", token, "{}", 200);
        assertTrue(nx.get("finished").asBoolean());
        JsonNode cross = nx.get("report").get("cross");
        assertFalse(cross.get("enough").asBoolean());
        assertTrue(cross.get("verdict").asText().contains("互相印证"));
    }

    @Test
    void 常规面试后的互证报告应与历史缺失考点对齐() throws Exception {
        String token = reg();
        finishNormalWeak(token);

        JsonNode s = postJson("/api/interviewer/start", token, body("positionId", "be", "qCount", 1), 200);
        JsonNode focus = s.get("selfFocus");
        assertTrue(focus.get("enough").asBoolean(), "有弱答案历史后 selfFocus 应生效");
        assertTrue(focus.get("tags").size() > 0, "应携带历史缺失考点");
        assertTrue(focus.get("tags").get(0).get("count").asInt() >= 1);
        assertTrue(focus.get("tags").get(0).has("q"), "应携带原题引用");
        assertTrue(focus.get("tags").get(0).has("qid"), "应携带来源题 qid（错题沉淀用）");

        // 盘问后收卷：cross 的 total 与 focus 对齐
        postJson("/api/interviewer/" + s.get("sessionId").asText() + "/ask",
                token, body("question", questionTags(token, s.get("question").get("qid").asText())), 200);
        JsonNode rep = postJson("/api/interviewer/" + s.get("sessionId").asText() + "/finish", token, "{}", 200);
        JsonNode cross = rep.get("cross");
        assertTrue(cross.get("enough").asBoolean());
        assertEquals(focus.get("tags").size(), cross.get("total").asInt());
        assertEquals(cross.get("total").asInt(),
                cross.get("covered").size() + cross.get("uncovered").size());
        assertTrue(cross.get("verdict").asText().contains("考点"));
    }

    /* ---------------- v2.3 漏洞生命周期 + 追问链 ---------------- */

    @Autowired private com.mocklens.repo.MistakeRepository mistakeRepo;
    @Autowired private com.mocklens.repo.LoopholeRepository loopholeRepo;

    @Test
    void 真漏洞沉淀进错题本并生成重练计划() throws Exception {
        String token = reg();
        finishNormalWeak(token);

        JsonNode s = postJson("/api/interviewer/start", token, body("positionId", "be", "qCount", 1), 200);
        // 直接收卷：历史弱项全部成为「两个角色都漏掉」的真漏洞
        JsonNode rep = postJson("/api/interviewer/" + s.get("sessionId").asText() + "/finish", token, "{}", 200);
        JsonNode cross = rep.get("cross");
        assertTrue(cross.get("uncovered").size() > 0, "不盘问直接收卷，历史弱项应全部算真漏洞");
        assertTrue(rep.get("nextPlan").size() > 0, "应为真漏洞生成下一场重练计划");
        assertTrue(rep.get("nextPlan").get(0).has("how"), "重练计划应带执行说明");
        assertTrue(rep.get("loopholeNote").asText().contains("错题本"), "收卷提示应说明已沉淀进错题本");

        // 错题本里真的多了条目（弱答案来源题），missingTags 含真漏洞考点
        String weakQid = cross.get("uncovered").get(0).get("qid").asText();
        assertFalse(weakQid.isBlank(), "真漏洞应携带来源题 qid");
        var m = mistakeRepo.findByOwnerIdAndQid(uidOf(token), weakQid);
        assertTrue(m.isPresent(), "真漏洞应已写入错题本");
        assertTrue(m.get().getMissingTags().contains(cross.get("uncovered").get(0).get("tag").asText()));

        // 漏洞追踪板：该考点已登记，状态为待盘问验证
        JsonNode board = getJson("/api/interviewer/loopholes", token);
        assertTrue(board.get("total").asInt() >= 1);
        JsonNode item = board.get("items").get(0);
        assertEquals(cross.get("uncovered").get(0).get("tag").asText(), item.get("tag").asText());
        assertEquals("待盘问验证", item.get("status").asText());
        assertTrue(item.get("missedCount").asInt() >= 1);
        assertTrue(item.has("quote"), "漏洞档案应保留用户原话证据");
    }

    @Test
    void 漏洞档案跨会话累计且换用户隔离() throws Exception {
        String token = reg();
        finishNormalWeak(token);
        // 两次互证收卷，真漏洞 missedCount 应累计
        for (int i = 0; i < 2; i++) {
            JsonNode s = postJson("/api/interviewer/start", token, body("positionId", "be", "qCount", 1), 200);
            postJson("/api/interviewer/" + s.get("sessionId").asText() + "/finish", token, "{}", 200);
        }
        String uid = uidOf(token);
        assertFalse(loopholeRepo.findByOwnerIdOrderByFoundAtDesc(uid).isEmpty(), "漏洞档案应已持久化");
        JsonNode board = getJson("/api/interviewer/loopholes", token);
        assertTrue(board.get("items").get(0).get("missedCount").asInt() >= 2, "跨会话应累计 missedCount");

        // 另一个用户看不到这份档案
        String other = reg();
        JsonNode otherBoard = getJson("/api/interviewer/loopholes", other);
        assertEquals(0, otherBoard.get("total").asInt());
    }

    @Test
    void 追问链分层深层考点需先聊开浅层() throws Exception {
        String token = reg();
        JsonNode s = postJson("/api/interviewer/start", token, body("positionId", "be", "qCount", 1), 200);
        JsonNode q = s.get("question");
        int hidden = q.get("hiddenCount").asInt();
        int deep = q.get("deepCount").asInt();
        String qid = q.get("qid").asText();
        String sid = s.get("sessionId").asText();

        // 逐个考点单独问，两轮扫完：第一轮可能被深层门槛挡回，第二轮全部挖出
        JsonNode kbq = json.readTree(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/kb/questions/" + qid).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        int hits = 0;
        int maxDepth = 0;
        int hitRounds = 0;
        for (int pass = 0; pass < 2 && hits < hidden; pass++) {
            for (JsonNode t : kbq.get("pointTags")) {
                if (hits >= hidden) break; // 全挖完后会话自动收题，继续问会 400
                JsonNode r = postJson("/api/interviewer/" + sid + "/ask",
                        token, body("question", "请具体讲讲" + t.asText() + "，为什么、边界和代价是什么？"), 200);
                int n = r.get("hitNew").asInt();
                if (n > 0) hitRounds++;
                hits += n;
                maxDepth = Math.max(maxDepth, r.get("depth").asInt());
            }
        }
        assertEquals(hidden, hits, "全部隐藏考点应被挖出（深层在浅层聊开后可挖）");
        if (deep >= 1) {
            assertTrue(maxDepth >= 2, "存在深层考点时应挖到第 2 层");
        }

        JsonNode nx = postJson("/api/interviewer/" + sid + "/next", token, "{}", 200);
        assertTrue(nx.get("finished").asBoolean());
        JsonNode rep = nx.get("report");
        assertTrue(rep.get("deepDug").asInt() >= (deep >= 1 ? 1 : 0));
        if (hitRounds >= 2) {
            assertTrue(rep.get("chainBonus").asInt() >= 5, "多轮命中的题应有链深度加成");
        }
    }

    @Test
    void 连续扑空时候选人逐级不耐烦() throws Exception {
        String token = reg();
        JsonNode s = postJson("/api/interviewer/start", token, body("qCount", 1), 200);
        String sid = s.get("sessionId").asText();
        JsonNode r1 = postJson("/api/interviewer/" + sid + "/ask", token, body("question", "你还有什么想说的吗"), 200);
        assertEquals(0, r1.get("hitNew").asInt());
        JsonNode r2 = postJson("/api/interviewer/" + sid + "/ask", token, body("question", "就这些吗？再多说点"), 200);
        assertEquals(0, r2.get("hitNew").asInt());
        JsonNode r3 = postJson("/api/interviewer/" + sid + "/ask", token, body("question", "真的没有别的了吗"), 200);
        assertTrue(r3.get("reply").asText().contains("没准备更多") || r3.get("reply").asText().contains("不耐烦")
                || r3.get("reply").asText().contains("没准备") || r3.get("tip").asText().contains("换"),
                "连续扑空后候选人应表现出不耐烦信号，提示该换话题");
    }

    private JsonNode getJson(String path, String token) throws Exception {
        MvcResult r = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get(path).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String uidOf(String token) throws Exception {
        return getJson("/api/auth/me", token).get("user").get("id").asText();
    }
}
