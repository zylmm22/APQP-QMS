package com.apqp.tools.product.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.List;

/** AI 识别确认后一次性建立产品结构树。 */
public record ProductStructureBulkRequest(
        @NotNull(message = "项目不能为空") Long projectId,
        @NotEmpty @Valid List<Node> nodes
) {

    public record Node(
            String name,
            String nodeType,
            Integer parentIndex,
            String code,
            String spec,
            String material,
            BigDecimal qty,
            Integer isSpecial,
            String specialSymbol,
            String remark
    ) {
    }
}
