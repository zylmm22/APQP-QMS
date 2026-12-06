package com.apqp.tools.fmea.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/** 用户勾选后把结构候选写进 fmea_structure；子节点类型由服务端按父节点推导。 */
public record FmeaAiStructureApplyRequest(
        @NotNull(message = "父结构节点不能为空") Long parentId,
        @NotEmpty(message = "请至少选择一条候选")
        @Valid List<Item> items
) {

    public record Item(
            @NotBlank(message = "名称不能为空") String name,
            String category
    ) {
    }
}
