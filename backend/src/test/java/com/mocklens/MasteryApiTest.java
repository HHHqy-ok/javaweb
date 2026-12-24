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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 考点掌握度与目标预测接口测试（v2.1）：
 * 走真实服务链路（开考→作答→结算）造出多场成绩递增的面试，
 * 验证 BKT 掌握度的方向性、遗忘衰减、账号隔离与回归预测口径。
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:mocklens-mastery-test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class MasteryApiTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private com.mocklens.service.MasteryService masteryService;

    private String newUser() {
        return "s" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private String register(String username) throws Exception {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("username", username);
        body.put("nickname", "掌握度测试");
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
        // 固定题目，保证「好答案命中考点、差答案全缺失」的对比可复现
        body.put("questionIds", java.util.List.of("be-01"));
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

    private static final String WEAK_ANSWER = "嗯，就是那个，随便调一下参数吧，具体的我也不太清楚，可能重启就好了。";
    private static final String GOOD_ANSWER = "结论先行：先看池子的实时指标再动手，监控线程池的活跃线程数、队列排队与等待情况，"
            + "确认是否打满、有没有拒绝和堆积；再区分是池子不够还是下游变慢：看下游的响应时间，若耗时与 RT 明显上升，"
            + "说明是下游变慢或请求阻塞在 IO 等待；扩池前先确认下游容量，比如数据库连接上限，避免把压力转嫁给下游。";

    private JsonNode getJson(String path, String token) throws Exception {
        MvcResult r = mvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /* ---------------- 1. 鉴权与空数据 ---------------- */

    @Test
    void 掌握度与预测接口未登录应返回401() throws Exception {
        mvc.perform(get("/api/stats/mastery")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/stats/forecast")).andExpect(status().isUnauthorized());
    }

    @Test
    void 新用户空数据应返回结构完整的零值() throws Exception {
        String token = register(newUser());
        JsonNode m = getJson("/api/stats/mastery", token);
        assertEquals(0, m.get("count").asInt());
        assertEquals(0, m.get("tagKinds").asInt());
        assertTrue(m.get("tags").isArray() && m.get("tags").isEmpty());
        assertTrue(m.get("advice").asText().contains("第一场"));

        JsonNode f = getJson("/api/stats/forecast", token);
        assertEquals(false, f.get("enough").asBoolean());
        assertEquals(75, f.get("target").asInt());
    }

    /* ---------------- 2. 掌握度方向性与证据计数 ---------------- */

    @Test
    void 答得好考点掌握度应高于答得差且命中数一致() throws Exception {
        String good = register(newUser());
        String bad = register(newUser());
        for (int i = 0; i < 2; i++) {
            finishOne(good, GOOD_ANSWER);
            finishOne(bad, WEAK_ANSWER);
        }

        JsonNode mg = getJson("/api/stats/mastery", good);
        JsonNode mb = getJson("/api/stats/mastery", bad);
        assertEquals(2, mg.get("count").asInt());
        assertTrue(mg.get("tagKinds").asInt() > 0, "好答案应命中至少一个考点");
        assertTrue(mb.get("tagKinds").asInt() > 0, "差答案也应留下缺失证据");

        int bestGood = 0;
        for (JsonNode t : mg.get("tags")) bestGood = Math.max(bestGood, t.get("mastery").asInt());
        int bestBad = 0;
        for (JsonNode t : mb.get("tags")) bestBad = Math.max(bestBad, t.get("mastery").asInt());
        assertTrue(bestGood > bestBad, "同样的题，好答案的最高掌握度必须高于差答案：" + bestGood + " vs " + bestBad);

        // 计数口径：obs = hits + misses
        for (JsonNode t : mg.get("tags")) {
            assertEquals(t.get("obs").asInt(), t.get("hits").asInt() + t.get("misses").asInt());
            assertTrue(t.get("mastery").asInt() >= 0 && t.get("mastery").asInt() <= 100);
            assertTrue(t.get("level").asText().length() > 0);
        }
    }

    @Test
    void 账号之间考点数据互相隔离() throws Exception {
        String a = register(newUser());
        String b = register(newUser());
        finishOne(a, GOOD_ANSWER);

        JsonNode ma = getJson("/api/stats/mastery", a);
        JsonNode mb = getJson("/api/stats/mastery", b);
        assertTrue(ma.get("tagKinds").asInt() > 0, "ma=" + ma);
        assertEquals(0, mb.get("tagKinds").asInt());
    }

    /* ---------------- 3. BKT 与遗忘衰减的纯函数口径 ---------------- */

    @Test
    void bkt连续命中掌握度不降且趋于高位封顶() {
        double p = com.mocklens.service.MasteryService.PRIOR;
        double prev = p;
        for (int i = 0; i < 20; i++) {
            p = com.mocklens.service.MasteryService.bkt(p, true);
            assertTrue(p >= prev, "连续命中不应下降");
            assertTrue(p <= 0.98, "封顶 0.98，留贝叶斯修正余地");
            prev = p;
        }
        assertTrue(prev > 0.9, "连续命中 20 次应接近上限");
        double missOnce = com.mocklens.service.MasteryService.bkt(prev, false);
        assertTrue(missOnce < prev, "一次失误应拉低掌握度");
    }

    @Test
    void 遗忘衰减随天数下降且按半衰期减半() {
        long now = System.currentTimeMillis();
        double fresh = com.mocklens.service.MasteryService.decay(0.8, now - 86400000L, now);
        double halfLife = com.mocklens.service.MasteryService.decay(0.8, now - (long) (45 * 86400000L), now);
        double none = com.mocklens.service.MasteryService.decay(0.8, null, now);
        assertTrue(fresh < 0.8 && fresh > 0.7);
        assertTrue(Math.abs(halfLife - 0.4) < 0.02, "45 天不练应约等于减半");
        assertEquals(0.8, none, 1e-9);
    }

    /* ---------------- 4. 目标预测回归口径 ---------------- */

    @Test
    void 成绩递增时应给出达标场次预测() throws Exception {
        String token = register(newUser());
        finishOne(token, WEAK_ANSWER);
        finishOne(token, GOOD_ANSWER);
        finishOne(token, GOOD_ANSWER);

        JsonNode f = getJson("/api/stats/forecast", token);
        assertEquals(true, f.get("enough").asBoolean());
        assertTrue(f.get("slope").asDouble() > 0, "递增成绩斜率应为正");
        int need = f.get("predictSessions").asInt(0);
        assertTrue(need >= 0, "应给出可达标场次数");
        assertTrue(f.get("message").asText().length() > 5);
    }

    @Test
    void 目标分默认75且预测尊重回归实现() {
        double[] fit = com.mocklens.service.MasteryService.regress(java.util.List.of(50, 60, 70));
        assertEquals(10.0, fit[0], 1e-6);
        assertEquals(50.0, fit[1], 1e-6);
        assertEquals(1.0, fit[2], 1e-6);

        double[] flat = com.mocklens.service.MasteryService.regress(java.util.List.of(70, 70, 70));
        assertEquals(0, flat[0], 1e-6);
        assertEquals(1.0, flat[2], 1e-6);
    }
}
