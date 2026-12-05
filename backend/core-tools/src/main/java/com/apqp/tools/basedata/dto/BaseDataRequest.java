package com.apqp.tools.basedata.dto;

import jakarta.validation.constraints.NotBlank;

public record BaseDataRequest(
        @NotBlank(message = "数据类型不能为空") String dataType,
        Long parentId,
        String code,
        @NotBlank(message = "名称不能为空") String name,
        String description,
        String category,
        String subCategory,
        String tags,
        String color,
        Integer sortOrder,
        Integer enabled
) {
}
