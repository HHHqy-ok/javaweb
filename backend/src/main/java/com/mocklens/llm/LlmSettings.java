package com.mocklens.llm;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 面试官大模型配置。
 * <p>
 * 默认对接火山方舟（豆包），接口协议是 OpenAI 兼容的 /chat/completions，
 * 所以换成 DeepSeek、通义、Kimi 甚至本地 vLLM 只需要改 base-url / model。
 * <p>
 * 密钥不写进仓库：用环境变量 ARK_API_KEY，或在 backend/application-local.yml 里配置
 * （该文件已被 .gitignore 忽略）。
 */
@Component
@ConfigurationProperties(prefix = "mocklens.llm")
public class LlmSettings {

    private static final Logger log = LoggerFactory.getLogger(LlmSettings.class);

    /** 启动时把生效的配置打出来（不打 Key），省得靠猜「到底开没开、思考关没关」。 */
    @PostConstruct
    void report() {
        if (!available()) {
            log.info("面试官话术：未配置 Key，全部走本地规则话术");
            return;
        }
        log.info("面试官话术：已启用 | 模型 {} | 思考 {} | 超时 {}ms",
                model, thinkingText(), timeoutMs);
    }

    /** YAML 会把不加引号的 off 解析成布尔，日志里直接还原成人话。 */
    private String thinkingText() {
        if (thinking == null) return "关";
        String t = thinking.trim().toLowerCase();
        if (t.equals("auto")) return "跟随服务端";
        return OpenAiCompatClient.thinkingOn(t) ? "开" : "关";
    }

    /** 总开关；关掉就完全走本地规则话术。 */
    private boolean enabled = true;

    /** 方舟默认地域是北京；海外或其他兼容服务换成自己的地址。 */
    private String baseUrl = "https://ark.cn-beijing.volces.com/api/v3";

    /** 方舟的 API Key（或任意 OpenAI 兼容服务的 key）。 */
    private String apiKey = "";

    /** 方舟支持「接入点 ID」（ep-xxxxxxxx）或模型名，两种都能直接填。 */
    private String model = "doubao-seed-2-1-lite-260915";

    /** 面试官要有变化，温度给高一点，但不能高到跑偏。 */
    private double temperature = 0.85;

    private int maxTokens = 400;

    /**
     * 思考模式开关：off（默认，关闭）/ auto（不传该字段）/ on（强制开启）。
     * <p>
     * 实测豆包 seed 系默认会先做一轮推理，单次追问要 35 秒、烧 2400+ reasoning tokens，
     * 而生成一句面试官问话根本不需要推理。关掉之后 1.6 秒出结果、语气也更自然。
     * 换 DeepSeek / 通义等不认这个字段的服务时改成 auto，避免报 400。
     */
    private String thinking = "off";

    /** 超时就退回规则话术，宁可少一句灵气，不能让用户干等。 */
    private int timeoutMs = 20000;

    /** 只有开关打开且填了 key 才算可用，缺一样就走本地兜底。 */
    public boolean available() {
        return enabled
                && apiKey != null && !apiKey.isBlank()
                && baseUrl != null && !baseUrl.isBlank()
                && model != null && !model.isBlank();
    }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }

    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey; }

    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }

    public double getTemperature() { return temperature; }
    public void setTemperature(double temperature) { this.temperature = temperature; }

    public int getMaxTokens() { return maxTokens; }
    public void setMaxTokens(int maxTokens) { this.maxTokens = maxTokens; }

    public String getThinking() { return thinking; }
    public void setThinking(String thinking) { this.thinking = thinking; }

    public int getTimeoutMs() { return timeoutMs; }
    public void setTimeoutMs(int timeoutMs) { this.timeoutMs = timeoutMs; }
}
