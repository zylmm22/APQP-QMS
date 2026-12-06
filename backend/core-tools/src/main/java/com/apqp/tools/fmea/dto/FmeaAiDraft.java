package com.apqp.tools.fmea.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/** AI 生成的 FMEA 候选草稿；只有用户确认后才允许写入业务表。 */
public record FmeaAiDraft(
        String mode,
        Long projectId,
        String type,
        Long structureId,
        String structureName,
        @Valid List<Candidate> candidates,
        List<String> warnings,
        String model
) {
    public record Characteristic(
            String code,
            @NotBlank(message = "特性名称不能为空") String charName,
            String category,
            String technicalRequirement,
            Boolean isSpecial,
            String specialSymbol
    ) {
    }

    /** 一行完整失效链；AP 始终由服务端按 S/O/D 查表重算。 */
    public record Candidate(
            @NotNull(message = "结构节点不能为空") Long structureId,
            String workElementName,
            String workElementCategory,
            String processStepFunction,
            String functionDesc,
            String functionCategory,
            String requirement,
            @Valid List<Characteristic> characteristics,
            String effectLevel,
            String impactScope,
            String effectDescription,
            @Min(value = 1, message = "严重度范围 1-10")
            @Max(value = 10, message = "严重度范围 1-10") Integer severity,
            @NotBlank(message = "失效模式不能为空") String failureMode,
            String causeType,
            String causeCategory,
            @NotBlank(message = "失效原因不能为空") String causeDescription,
            String preventionControls,
            @Min(value = 1, message = "频度范围 1-10")
            @Max(value = 10, message = "频度范围 1-10") Integer occurrence,
            String detectionControls,
            @Min(value = 1, message = "探测度范围 1-10")
            @Max(value = 10, message = "探测度范围 1-10") Integer detection,
            String actionPriority,
            String suggestedOptimization,
            String actionType,
            String rationale
    ) {
    }
}
