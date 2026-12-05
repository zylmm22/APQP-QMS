package com.apqp.tools.ai;

import lombok.Data;
import lombok.ToString;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * AI 配置：云端 OpenAI-compatible 与本地 Ollama 共用。
 *
 * <p>管理员保存配置时以一个不可变快照原子替换运行时设置，确保每个请求的 provider、URL、
 * 模型和凭证来自同一版本。云端 API Key 与 Ollama 代理 Key 分离，绝不跨 provider 复用。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "apqp.ai")
public class AiProperties {

    public static final String PROVIDER_OPENAI_COMPATIBLE = "OPENAI_COMPATIBLE";
    public static final String PROVIDER_OLLAMA = "OLLAMA";

    private volatile String provider = PROVIDER_OPENAI_COMPATIBLE;

    /** 关闭后识别接口直接返回「未启用」。 */
    private volatile boolean enabled = true;

    /** 例如 https://api.deepseek.com 或 http://localhost:11434/v1 */
    private volatile String baseUrl = "https://api.deepseek.com";

    /** 云端兼容 API Key。 */
    @ToString.Exclude
    private volatile String apiKey = "";

    /** Ollama 代理的可选 Key，与云端 Key 分离。 */
    @ToString.Exclude
    private volatile String ollamaApiKey = "";

    private volatile String model = "deepseek-flash";

    /** 本地推理模型可能较慢，默认仍保留云端既有超时。 */
    private volatile int timeoutSeconds = 180;

    private volatile int maxTokens = 40000;

    public boolean configured() {
        return snapshot().configured();
    }

    public String endpoint() {
        return endpoint(snapshot().baseUrl());
    }

    /** 当前请求只读取一次，避免运行中切换 Provider 时 URL 与凭证来自不同配置。 */
    public RuntimeConfig snapshot() {
        return new RuntimeConfig(enabled, normalizeProvider(provider), baseUrl, apiKey,
                ollamaApiKey, model, timeoutSeconds, maxTokens);
    }

    /** 将持久配置作为一个整体发布；数据库更新成功后才调用。 */
    public synchronized void apply(RuntimeConfig config) {
        this.enabled = config.enabled();
        this.provider = normalizeProvider(config.provider());
        this.baseUrl = config.baseUrl();
        this.apiKey = config.apiKey();
        this.ollamaApiKey = config.ollamaApiKey();
        this.model = config.model();
        this.timeoutSeconds = config.timeoutSeconds();
        this.maxTokens = config.maxTokens();
    }

    public static String normalizeProvider(String provider) {
        return PROVIDER_OLLAMA.equalsIgnoreCase(provider == null ? "" : provider.trim())
                ? PROVIDER_OLLAMA : PROVIDER_OPENAI_COMPATIBLE;
    }

    public static String endpoint(String configuredBaseUrl) {
        String base = configuredBaseUrl == null ? "" : configuredBaseUrl.trim();
        if (base.endsWith("/chat/completions")) {
            return base;
        }
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/chat/completions";
    }

    public record RuntimeConfig(boolean enabled, String provider, String baseUrl,
                                String apiKey, String ollamaApiKey, String model,
                                int timeoutSeconds, int maxTokens) {
        public boolean isOllama() {
            return PROVIDER_OLLAMA.equals(provider);
        }

        public boolean configured() {
            return enabled && StringUtils.hasText(baseUrl) && StringUtils.hasText(model)
                    && (isOllama() || StringUtils.hasText(apiKey));
        }

        public String endpoint() {
            return AiProperties.endpoint(baseUrl);
        }

        public String authorizationKey() {
            return isOllama() ? ollamaApiKey : apiKey;
        }
    }
}
