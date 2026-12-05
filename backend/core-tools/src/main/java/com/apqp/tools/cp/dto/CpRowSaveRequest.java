package com.apqp.tools.cp.dto;

import jakarta.validation.constraints.NotBlank;

import java.math.BigDecimal;

public record CpRowSaveRequest(
        Long stepId,
        String stepNo,
        String stepName,
        @NotBlank(message = "过程特性不能为空") String processChar,
        String specialSymbol,
        String productChar,
        String specTol,
        String controlMethod,
        String sampleSize,
        Integer freqValue,
        String freqUnit,
        String freqTrigger,
        String controlMethodType,
        String reactionPlan,
        /** 是否应用统计过程控制；只有勾选的行才会同步进 SPC 监控项 */
        Boolean spcApplied,
        /** 控制图类型：XBAR-R / XBAR-S / X-MR / P / NP / C / U */
        String spcChartType,
        String spcNote,
        /** 数值目标值（标称值），同步到 SPC */
        BigDecimal spcTarget,
        /** 数值规格下限，同步到 SPC；与 spcUsl 同时填写时必须小于上限 */
        BigDecimal spcLsl,
        /** 数值规格上限，同步到 SPC */
        BigDecimal spcUsl
) {
}
