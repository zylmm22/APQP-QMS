package com.apqp.tools.fmea.dto;

import jakarta.validation.constraints.NotBlank;

public record CharacteristicLibraryRequest(
        @NotBlank(message = "特性库范围不能为空") String scopeType,
        String code,
        @NotBlank(message = "特性描述不能为空") String description,
        String category,
        String technicalRequirement,
        String specialSymbol
) {
}
