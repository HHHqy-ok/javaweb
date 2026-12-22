package com.mocklens;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 知识库查询接口回归：/api/kb/units、/api/kb/units/{id}、/api/kb/search。
 * 补齐后 35 个接口全部有接口级测试覆盖。
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:mocklens-kbq-test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class KbQueryApiTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;

    private String token() throws Exception {
        String u = "k" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        MvcResult r = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/auth/register")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + u + "\",\"password\":\"pass123456\"}"))
                .andExpect(status().isCreated()).andReturn();
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8)).get("token").asText();
    }

    @Test
    void unitsListAndFilterByPosition() throws Exception {
        String tk = token();
        JsonNode all = getJson("/api/kb/units", tk, 200);
        assertTrue(all.size() > 0);
        String firstPos = all.get(0).get("pos").asText();
        JsonNode filtered = getJson("/api/kb/units?pos=" + firstPos, tk, 200);
        for (JsonNode u : filtered) assertEquals(firstPos, u.get("pos").asText());
        // 未知岗位返回空列表而非报错
        JsonNode empty = getJson("/api/kb/units?pos=nope", tk, 200);
        assertEquals(0, empty.size());
    }

    @Test
    void unitDetailHasCoreAndSample() throws Exception {
        String tk = token();
        JsonNode all = getJson("/api/kb/units", tk, 200);
        String id = all.get(0).get("id").asText();
        JsonNode u = getJson("/api/kb/units/" + id, tk, 200);
        assertTrue(u.has("title") && u.has("core") && u.has("sample"));
        getJson("/api/kb/units/nope", tk, 404);
    }

    @Test
    void searchReturnsRankedResults() throws Exception {
        String tk = token();
        // kw=线程池（URL 编码）
        JsonNode hits = getJson("/api/kb/search?q=%E7%BA%BF%E7%A8%8B%E6%B1%A0", tk, 200);
        assertTrue(hits.size() > 0 && hits.size() <= 10);
        JsonNode first = hits.get(0);
        assertTrue(first.has("id") && first.has("title") && first.has("core"));
        // 空关键词返回池内前 limit 条，不报错
        JsonNode empty = getJson("/api/kb/search?q=", tk, 200);
        assertTrue(empty.size() > 0 && empty.size() <= 5);
        // 未登录 401
        mvc.perform(get("/api/kb/search?q=x")).andExpect(status().isUnauthorized());
    }

    private JsonNode getJson(String path, String token, int expect) throws Exception {
        MvcResult r = mvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andExpect(status().is(expect)).andReturn();
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
