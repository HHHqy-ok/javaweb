package com.mocklens;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 接口层集成测试（MockMvc + 内存 H2）。
 * 覆盖课程要求的四类场景：鉴权、参数校验、业务主流程、越权隔离。
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:mocklens-test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class ApiIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    private static final String RESUME = """
            求职意向：Java 后端开发工程师
            专业技能：熟悉 Java 与 JVM 内存模型，能用 Spring Boot 开发 REST 接口；
            熟练使用 MySQL，理解索引与事务；使用 Redis 做过缓存与分布式锁；
            了解并发编程与线程池，用消息队列做过异步解耦。
            """;

    /* ---------------- 工具 ---------------- */

    private String register(String username) throws Exception {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("username", username);
        body.put("nickname", "测试同学");
        body.put("password", "pass123456");

        MvcResult r = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn();
        return json.readTree(r.getResponse().getContentAsString()).get("token").asText();
    }

    private String newUser() {
        return "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private String startSession(String token, int count) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("positionId", "be");
        body.put("level", "standard");
        body.put("count", count);
        body.put("mode", "text");

        MvcResult r = mvc.perform(post("/api/sessions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn();
        return json.readTree(r.getResponse().getContentAsString()).get("sessionId").asText();
    }

    /* ---------------- 1. 鉴权 ---------------- */

    @Test
    void 未带令牌访问业务接口应返回401() throws Exception {
        mvc.perform(get("/api/sessions"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/meta"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 注册后可登录并能取到当前用户() throws Exception {
        String u = newUser();
        String token = register(u);

        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.username").value(u));
    }

    @Test
    void 重复注册应返回409() throws Exception {
        String u = newUser();
        register(u);

        Map<String, String> body = Map.of("username", u, "nickname", "重复", "password", "pass123456");
        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isConflict());
    }

    @Test
    void 密码错误应返回401() throws Exception {
        String u = newUser();
        register(u);

        Map<String, String> body = Map.of("username", u, "password", "wrong-password");
        mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 退出后令牌立即失效() throws Exception {
        String token = register(newUser());

        mvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    /* ---------------- 2. 参数校验 ---------------- */

    @Test
    void 缺少岗位时创建会话应返回400() throws Exception {
        String token = register(newUser());

        mvc.perform(post("/api/sessions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"count\":4}"))
                .andExpect(status().isBadRequest());
    }

    /* ---------------- 3. 主流程 ---------------- */

    @Test
    void 指定题目组卷应按所选顺序出题() throws Exception {
        String token = register(newUser());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("positionId", "be");
        body.put("level", "basic");
        body.put("mode", "text");
        body.put("questionIds", java.util.List.of("be-02", "be-05"));

        MvcResult r = mvc.perform(post("/api/sessions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode d = json.readTree(r.getResponse().getContentAsString());
        assertEquals(2, d.get("questionCount").asInt());
        assertEquals("be-02", d.get("questions").get(0).get("id").asText());
        assertEquals("be-05", d.get("questions").get(1).get("id").asText());
    }

    @Test
    void 作答到结算应产出六维报告() throws Exception {
        String token = register(newUser());
        String sid = startSession(token, 1);

        String answer = "结论先说：用数组加链表加红黑树。原理上链表长度到 8 且容量至少 64 就树化，"
                + "查询从 O(n) 降到 O(log n)；代价是节点内存变大，边界是容量不足时先扩容。";
        mvc.perform(post("/api/sessions/" + sid + "/answers")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("text", answer, "durationMs", 60000))))
                .andExpect(status().isOk());

        mvc.perform(post("/api/sessions/" + sid + "/finish")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        mvc.perform(get("/api/sessions/" + sid + "/report")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dims.tech").exists())
                .andExpect(jsonPath("$.dims.depth").exists())
                .andExpect(jsonPath("$.total").isNumber());
    }

    /* ---------------- 4. 越权隔离 ---------------- */

    @Test
    void 访问他人会话应返回404而不是403() throws Exception {
        String tokenA = register(newUser());
        String tokenB = register(newUser());
        String sid = startSession(tokenA, 2);

        mvc.perform(get("/api/sessions/" + sid).header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/sessions/" + sid + "/report").header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/sessions/" + sid).header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());

        // 本人仍然读得到，说明上面的 404 是权限判断而不是记录不存在
        mvc.perform(get("/api/sessions/" + sid).header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk());
    }

    @Test
    void 档案分页应返回完整分页结构() throws Exception {
        String token = register(newUser());
        String sid = startSession(token, 1);

        // 先作答一题，否则没有可结算的内容（finish 会拒绝空场次）
        mvc.perform(post("/api/sessions/" + sid + "/answers")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "text", "结论是数组加链表，链表长了会树化；边界是容量不足时先扩容，代价是内存变大。"))))
                .andExpect(status().isOk());

        mvc.perform(post("/api/sessions/" + sid + "/finish")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        mvc.perform(get("/api/sessions?page=0&size=5").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.total").isNumber())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.pages").isNumber())
                .andExpect(jsonPath("$.trend").isArray())
                .andExpect(jsonPath("$.agg.best").isNumber());
    }

    /* ---------------- 5. 简历解析 ---------------- */

    @Test
    void 粘贴文本应推荐到后端岗位() throws Exception {
        String token = register(newUser());

        MvcResult r = mvc.perform(post("/api/resume/parse-text")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("text", RESUME))))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode d = json.readTree(r.getResponse().getContentAsString());
        assertEquals("be", d.get("recommend").get("positionId").asText());
        assertTrue(d.get("recommend").get("questionIds").size() >= 4, "推荐题目至少 4 道");
        assertTrue(d.get("skills").size() >= 5, "至少识别出 5 个技能词");
    }

    @Test
    void 上传txt简历应解析成功() throws Exception {
        String token = register(newUser());

        MockMultipartFile file = new MockMultipartFile(
                "file", "resume.txt", "text/plain", RESUME.getBytes(StandardCharsets.UTF_8));

        mvc.perform(multipart("/api/resume/parse").file(file)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fileName").value("resume.txt"))
                .andExpect(jsonPath("$.recommend.positionId").value("be"));
    }

    @Test
    void 文本过短应返回400() throws Exception {
        String token = register(newUser());

        mvc.perform(post("/api/resume/parse-text")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("text", "太短了"))))
                .andExpect(status().isBadRequest());
    }
}
