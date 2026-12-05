package com.apqp.tools.pfd.dto;

import jakarta.validation.constraints.NotBlank;

public record StepSaveRequest(
        String stepNo,
        @NotBlank(message = "工序名称不能为空") String name,
        String stepType,
        Long parentStepId,
        String materialName,
        String equipment,
        String measurementEquipment,
        String fixture,
        String inputDesc,
        String outputDesc,
        String productChar,
        String processChar,
        String specialSymbol,
        String keyChar,
        String controlMethod,
        Integer posX,
        Integer posY,
        String status,
        String remark
) {
}
