package com.apqp.tools.ai.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 系统管理中的 AI 配置保存请求；apiKey 留空表示保留原密钥。 */
public record AiConfigSaveRequest(
        String provider,
        Boolean enabled,
        @NotBlank(message = "API 地址不能为空")
        @Size(max = 300, message = "API 地址不能超过 300 个字符") String baseUrl,
        @NotBlank(message = "模型名称不能为空")
        @Size(max = 100, message = "模型名称不能超过 100 个字符") String model,
        @Size(max = 500, message = "云端 API Key 不能超过 500 个字符") String apiKey,
        Boolean clearApiKey,
        @Size(max = 500, message = "Ollama API Key 不能超过 500 个字符") String ollamaApiKey,
        Boolean clearOllamaApiKey,
        @Min(value = 30, message = "超时时间不能少于 30 秒")
        @Max(value = 600, message = "超时时间不能超过 600 秒") Integer timeoutSeconds,
        @Min(value = 1000, message = "最大输出 Token 不能少于 1000")
        @Max(value = 128000, message = "最大输出 Token 不能超过 128000") Integer maxTokens
) {
}
