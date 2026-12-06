package com.apqp.tools.ai;

import com.apqp.common.exception.BizException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 调用视觉模型，返回严格 JSON。
 *
 * <p>只用 JDK 自带的 HttpClient，不引入额外 SDK：不同厂商的 OpenAI 兼容接口
 * 只差 base-url 与 model，请求体完全一样。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiVisionService {

    private static final String DATA_PREFIX = "data:" + "image/";

    private final AiProperties properties;
    private final ObjectMapper objectMapper;

    /** 模型偶尔输出未转义控制字符 / 单引号 / 尾逗号，严格解析会失败。 */
    private static final ObjectMapper LENIENT = tools.jackson.databind.json.JsonMapper.builder()
            .enable(tools.jackson.core.json.JsonReadFeature.ALLOW_SINGLE_QUOTES)
            .enable(tools.jackson.core.json.JsonReadFeature.ALLOW_TRAILING_COMMA)
            .enable(tools.jackson.core.json.JsonReadFeature.ALLOW_BACKSLASH_ESCAPING_ANY_CHARACTER)
            .build();


    public boolean configured() {
        return properties.configured();
    }

    public String model() {
        return properties.snapshot().model();
    }

    private AiProperties.RuntimeConfig requireConfigured(String action) {
        AiProperties.RuntimeConfig config = properties.snapshot();
        if (!config.configured()) {
            String provider = config.isOllama() ? "Ollama 本地模型" : "云端兼容 API";
            throw new BizException(action + "未配置：请在“系统管理 → AI 配置”启用并配置" + provider);
        }
        return config;
    }

    /** 纯文本 JSON 生成：FMEA 候选失效等场景复用同一套传输、错误映射和宽容 JSON 解析。 */
    public JsonNode complete(String prompt) {
        return complete(null, prompt);
    }

    /** 带系统提示词的纯文本 JSON 生成；OpenAI 兼容接口与 Ollama 使用同一种消息结构。 */
    public JsonNode complete(String systemPrompt, String prompt) {
        AiProperties.RuntimeConfig config = requireConfigured("AI");
        if (!StringUtils.hasText(prompt)) {
            throw new BizException("AI 提示词为空");
        }
        List<Map<String, String>> messages = new ArrayList<>();
        if (StringUtils.hasText(systemPrompt)) {
            messages.add(Map.of("role", "system", "content", systemPrompt));
        }
        messages.add(Map.of("role", "user", "content", prompt));
        Map<String, Object> body = Map.of(
                "model", config.model(),
                "messages", messages,
                "temperature", 0,
                "max_tokens", config.maxTokens()
        );
        return send(body, "AI 生成", config);
    }

    /**
     * @param imageDataUrl 形如 data:image/... 的 data URL
     * @param prompt       要求模型只输出 JSON 的提示词
     */
    public JsonNode recognize(String imageDataUrl, String prompt) {
        AiProperties.RuntimeConfig config = requireConfigured("AI 识别");
        if (!StringUtils.hasText(imageDataUrl) || !imageDataUrl.startsWith(DATA_PREFIX)) {
            throw new BizException("没有可识别的图片，请先上传或粘贴截图");
        }
        if (imageDataUrl.length() > 9_000_000) {
            throw new BizException("图片过大（上限约 7MB），请先压缩截图");
        }

        Map<String, Object> body = Map.of(
                "model", config.model(),
                "messages", List.of(Map.of(
                        "role", "user",
                        "content", List.of(
                                Map.of("type", "image_url",
                                        "image_url", Map.of("url", imageDataUrl)),
                                Map.of("type", "text", "text", prompt)
                        )
                )),
                "temperature", 0,
                "max_tokens", config.maxTokens()
        );
        return send(body, "AI 识别", config);
    }

    private JsonNode send(Map<String, Object> body, String action,
                          AiProperties.RuntimeConfig config) {
        HttpRequest request;
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(config.endpoint()))
                    .timeout(Duration.ofSeconds(Math.max(30, config.timeoutSeconds())))
                    .header("Content-Type", "application/json");
            // Ollama 本地默认无认证；云端或显式配置了 Ollama 代理 Key 时才发送凭证。
            if (StringUtils.hasText(config.authorizationKey())) {
                builder.header("Authorization", "Bearer " + config.authorizationKey());
            }
            request = builder
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                    .build();
        } catch (Exception exception) {
            throw new BizException(action + "请求构造失败：" + exception.getMessage());
        }

        String response;
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(20))
                    .build();
            HttpResponse<String> httpResponse = client.send(request,
                    HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
            if (httpResponse.statusCode() / 100 != 2) {
                throw new BizException(action + "失败（HTTP " + httpResponse.statusCode() + "）："
                        + excerpt(httpResponse.body()));
            }
            response = httpResponse.body();
        } catch (HttpTimeoutException exception) {
            throw new BizException(action + "超时（" + config.timeoutSeconds() + " 秒），请稍后重试");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new BizException(action + "被中断");
        } catch (java.io.IOException exception) {
            throw new BizException(action + "网络错误：" + exception.getMessage());
        }

        String content;
        String finishReason;
        try {
            JsonNode root = objectMapper.readTree(response);
            JsonNode choice = root.path("choices").path(0);
            content = choice.path("message").path("content").asText("");
            finishReason = choice.path("finish_reason").asText("");
        } catch (Exception exception) {
            throw new BizException(action + "返回的不是合法 JSON：" + excerpt(response));
        }
        if (!StringUtils.hasText(content)) {
            throw new BizException(action + "没有返回结果，请稍后重试");
        }
        if ("length".equals(finishReason)) {
            throw new BizException(action + "输出被截断（超出 max-tokens），请调大 apqp.ai.max-tokens 后重试");
        }
        return parseJson(content);
    }

    /**
     * 模型常把 JSON 包在 ```json 代码块里，或前后带一句解释；这里只取第一个对象。
     *
     * <p>中文长文本里偶尔会出现未转义的换行/制表符，严格解析会失败，
     * 所以用宽容模式再解析一次；仍失败才报错。</p>
     */
    JsonNode parseJson(String content) {
        String text = content.trim();
        int objectStart = text.indexOf('{');
        int arrayStart = text.indexOf('[');
        boolean array = arrayStart >= 0 && (objectStart < 0 || arrayStart < objectStart);
        int start = array ? arrayStart : objectStart;
        int end = array ? text.lastIndexOf(']') : text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new BizException("AI 返回内容里没有 JSON：" + excerpt(text));
        }
        String json = text.substring(start, end + 1);
        try {
            return objectMapper.readTree(json);
        } catch (Exception ignored) {
            // 宽容模式兜底
        }
        try {
            return LENIENT.readTree(escapeControlChars(json));
        } catch (Exception exception) {
            throw new BizException("AI 返回的 JSON 解析失败：" + excerpt(text));
        }
    }

    /**
     * 把字符串内部未转义的控制字符改成合法转义。
     *
     * <p>模型有时在 JSON 字符串里直接输出换行或制表符（截图里有换行文字时尤其常见），
     * 严格解析会直接失败。字符串外的换行本来就是合法空白，保持原样。</p>
     */
    private String escapeControlChars(String json) {
        StringBuilder out = new StringBuilder(json.length() + 32);
        boolean inString = false;
        boolean escaped = false;
        for (int index = 0; index < json.length(); index++) {
            char ch = json.charAt(index);
            if (inString) {
                if (escaped) {
                    escaped = false;
                    out.append(ch);
                    continue;
                }
                if (ch == '\\') {
                    escaped = true;
                    out.append(ch);
                    continue;
                }
                if (ch == '"') {
                    inString = false;
                    out.append(ch);
                    continue;
                }
                if (ch < 0x20) {
                    switch (ch) {
                        case '\n' -> out.append("\\n");
                        case '\r' -> out.append("\\r");
                        case '\t' -> out.append("\\t");
                        default -> out.append(' ');
                    }
                    continue;
                }
                out.append(ch);
            } else {
                if (ch == '"') {
                    inString = true;
                }
                out.append(ch);
            }
        }
        return out.toString();
    }

    private String excerpt(String text) {
        if (text == null) {
            return "";
        }
        String clean = text.replaceAll("\\s+", " ").trim();
        return clean.length() <= 300 ? clean : clean.substring(0, 300) + "…";
    }
}
