package com.apqp.tools.fmea.dto;

import jakarta.validation.constraints.NotBlank;

public record StructureSaveRequest(
        Long parentId,
        @NotBlank(message = "节点类型不能为空") String nodeType,
        @NotBlank(message = "名称不能为空") String name,
        String functionDesc,
        String functionCategory,
        /** 功能要求 */
        String requirement,
        /** 工作要素分类 */
        String workElementCategory,
        /** 结构图描点位置（百分比），空表示不在结构图上显示 */
        Double posX,
        Double posY
) {
    public StructureSaveRequest(Long parentId, String nodeType, String name,
                                String functionDesc, String requirement,
                                Double posX, Double posY) {
        this(parentId, nodeType, name, functionDesc, null, requirement, null, posX, posY);
    }
}
