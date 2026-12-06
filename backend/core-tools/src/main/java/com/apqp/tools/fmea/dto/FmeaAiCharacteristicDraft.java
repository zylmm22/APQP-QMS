package com.apqp.tools.fmea.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.List;

/** 分层推导第 2 层：基于已选功能生成特性候选；只读，不写库。 */
public record FmeaAiCharacteristicDraft(
        String mode,
        Long projectId,
        String type,
        Long structureId,
        String structureName,
        List<CharacteristicCandidate> characteristics,
        List<String> warnings,
        String model
) {

    /** functionDesc 用于前端按功能分组展示。 */
    public record CharacteristicCandidate(
            String functionDesc,
            String code,
            @NotBlank(message = "特性名称不能为空") String charName,
            String category,
            String technicalRequirement,
            Boolean isSpecial,
            String specialSymbol,
            String rationale,
            String source
    ) {
    }
}
