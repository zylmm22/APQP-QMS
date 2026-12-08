package com.apqp.tools.fmea.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 在「添加失效原因」弹窗内采纳 AI 原因：先写入要素失效行，再建立引用，二者同一事务。
 */
public record FmeaAiCauseApplyRequest(
        @NotNull Long sourceRowId,
        @NotEmpty List<@Valid Item> items
) {
    public record Item(
            @NotBlank String description,
            String causeCategory,
            Integer occurrence,
            Integer detection,
            String pcDesc,
            String dcDesc,
            /** 选择已有工序要素时传入 */
            Long targetElementStructureId,
            /** 需要新建要素时传入分类（人/机/料/法/环）与名称 */
            String createElementCategory,
            String createElementName
    ) {
    }
}
