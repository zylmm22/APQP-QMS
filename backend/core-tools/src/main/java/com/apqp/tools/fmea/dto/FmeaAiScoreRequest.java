package com.apqp.tools.fmea.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** 前端微调 S/O/D 后，请求服务端按 AP 矩阵重新校验。 */
public record FmeaAiScoreRequest(
        @NotNull(message = "严重度不能为空")
        @Min(value = 1, message = "严重度范围 1-10")
        @Max(value = 10, message = "严重度范围 1-10") Integer severity,
        @NotNull(message = "频度不能为空")
        @Min(value = 1, message = "频度范围 1-10")
        @Max(value = 10, message = "频度范围 1-10") Integer occurrence,
        @NotNull(message = "探测度不能为空")
        @Min(value = 1, message = "探测度范围 1-10")
        @Max(value = 10, message = "探测度范围 1-10") Integer detection
) {
}
