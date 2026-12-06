package com.apqp.tools.fmea.dto;

import jakarta.validation.constraints.NotBlank;

/** 采纳到结构节点的特性值；功能/特性推导与 profile 写入共用。 */
public record FmeaAiCharacteristic(
        String code,
        @NotBlank(message = "特性名称不能为空") String charName,
        String category,
        String technicalRequirement,
        Boolean isSpecial,
        String specialSymbol
) {
}
