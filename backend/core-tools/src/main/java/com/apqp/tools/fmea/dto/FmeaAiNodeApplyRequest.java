package com.apqp.tools.fmea.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/** 用户勾选后把单类型 AI 候选写成独立分析节点；只写该类型的字段。 */
public record FmeaAiNodeApplyRequest(
        @NotNull(message = "结构节点不能为空") Long structureId,
        Long sourceRowId,
        @NotBlank(message = "推导类型不能为空") String kind,
        @NotEmpty(message = "请至少选择一条候选")
        @Valid List<Item> items
) {

    public record Item(
            @NotBlank(message = "描述不能为空") String description,
            String impactScope,
            @Min(value = 1, message = "严重度范围 1-10")
            @Max(value = 10, message = "严重度范围 1-10") Integer severity,
            @Min(value = 1, message = "频度范围 1-10")
            @Max(value = 10, message = "频度范围 1-10") Integer occurrence,
            @Min(value = 1, message = "探测度范围 1-10")
            @Max(value = 10, message = "探测度范围 1-10") Integer detection,
            String causeCategory
    ) {
    }
}
