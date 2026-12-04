package com.apqp.tools.product.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record ProductNodeSaveRequest(
        @NotNull(message = "项目不能为空") Long projectId,
        Long parentId,
        @NotBlank(message = "节点类型不能为空") String nodeType,
        String code,
        @NotBlank(message = "名称不能为空") String name,
        Integer seq,
        String spec,
        String material,
        BigDecimal qty,
        Integer isSpecial,
        String specialSymbol,
        String remark
) {
}
