package com.mocklens.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenAI 兼容协议的客户端实现。
 * 火山方舟（豆包）、DeepSeek、通义、Kimi、Ollama、vLLM 都吃这套 /chat/completions。
 * 直接用 JDK 的 HttpClient，不额外引依赖，超时也更好控。
 */
@Component
public class OpenAiCompatClient implements LlmClient {

    private final LlmSettings settings;
    private final ObjectMapper mapper;
    private final HttpClient http;

    public OpenAiCompatClient(LlmSettings settings, ObjectMapper mapper) {
        this.settings = settings;
        this.mapper = mapper;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(1000, settings.getTimeoutMs())))
                .build();
    }

    @Override
    public boolean available() {
        return settings.available();
    }

    @Override
    public String chat(String system, String user) throws Exception {
        String url = settings.getBaseUrl().replaceAll("/+$", "") + "/chat/completions";

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", settings.getModel());
        body.put("messages", List.of(
                Map.of("role", "system", "content", system),
                Map.of("role", "user", "content", user)
        ));
        body.put("temperature", settings.getTemperature());
        body.put("max_tokens", settings.getMaxTokens());
        body.put("stream", false);

        // 方舟的 seed 系默认「先思考再回答」，一句面试官问话能想 35 秒、烧 2400 个推理 token。
        // 关掉之后 1.6 秒出结果，语气反而更口语。不认这个字段的服务设成 auto 即可。
        // 注意 YAML 会把不加引号的 off/on 解析成布尔，绑到这里就成了 "false"/"true"，两种写法都要认。
        String thinking = settings.getThinking() == null ? "off" : settings.getThinking().trim().toLowerCase();
        if (!thinking.equals("auto")) {
            body.put("thinking", Map.of("type", thinkingOn(thinking) ? "enabled" : "disabled"));
        }

        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMillis(settings.getTimeoutMs()))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + settings.getApiKey())
                .POST(HttpRequest.BodyPublishers.ofString(
                        mapper.writeValueAsString(body), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() < 200 || res.statusCode() >= 300) {
            throw new IllegalStateException("模型接口返回 " + res.statusCode() + "：" + brief(res.body()));
        }
        JsonNode node = mapper.readTree(res.body());
        JsonNode content = node.path("choices").path(0).path("message").path("content");
        if (content.isMissingNode() || content.asText().isBlank()) {
            throw new IllegalStateException("模型返回内容为空：" + brief(res.body()));
        }
        return content.asText();
    }

    /** off / false / no / disabled 都算关；on / true / yes / enabled 都算开。 */
    static boolean thinkingOn(String v) {
        if (v == null) return false;
        String t = v.trim().toLowerCase();
        return t.equals("on") || t.equals("true") || t.equals("yes") || t.equals("enabled");
    }

    /** 报错信息里带一点原文，够定位问题又不至于把日志刷爆。 */
    private static String brief(String s) {
        if (s == null) return "";
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() > 300 ? t.substring(0, 300) + "…" : t;
    }
}
