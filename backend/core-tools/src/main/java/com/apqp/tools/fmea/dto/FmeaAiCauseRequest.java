package com.apqp.tools.fmea.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** 环形菜单局部推导：已知失效模式，推导 4M1E 原因和控制建议。 */
public record FmeaAiCauseRequest(
        @NotNull(message = "结构节点不能为空") Long structureId,
        @NotBlank(message = "失效模式不能为空") String failureMode,
        @Min(value = 1, message = "严重度范围 1-10")
        @Max(value = 10, message = "严重度范围 1-10") Integer severity
) {
}
