package com.apqp.tools.fmea.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.List;

/** 分层推导第 1 层：聚焦节点的功能候选；只读，不写库。 */
public record FmeaAiFunctionDraft(
        String mode,
        Long projectId,
        String type,
        Long structureId,
        String structureName,
        List<FunctionCandidate> functions,
        List<String> warnings,
        String model
) {

    public record FunctionCandidate(
            @NotBlank(message = "功能描述不能为空") String functionDesc,
            String functionCategory,
            String requirement,
            String rationale,
            String source
    ) {
    }
}
