package com.mocklens.llm;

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

    /** 总开关；关掉就完全走本地规则话术。 */
    private boolean enabled = true;

    /** 方舟默认地域是北京；海外或其他兼容服务换成自己的地址。 */
    private String baseUrl = "https://ark.cn-beijing.volces.com/api/v3";

    /** 方舟的 API Key（或任意 OpenAI 兼容服务的 key）。 */
    private String apiKey = "";

    /** 方舟支持「接入点 ID」（ep-xxxxxxxx）或模型名，两种都能直接填。 */
    private String model = "doubao-seed-1-6-250615";

    /** 面试官要有变化，温度给高一点，但不能高到跑偏。 */
    private double temperature = 0.85;

    private int maxTokens = 400;

    /** 超时就退回规则话术，宁可少一句灵气，不能让用户干等。 */
    private int timeoutMs = 15000;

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

    public int getTimeoutMs() { return timeoutMs; }
    public void setTimeoutMs(int timeoutMs) { this.timeoutMs = timeoutMs; }
}
