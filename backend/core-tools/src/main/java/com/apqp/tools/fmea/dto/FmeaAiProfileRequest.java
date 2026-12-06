package com.apqp.tools.fmea.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** 只采纳功能/特性：写回聚焦节点的空功能字段并追加特性，不创建失效行。 */
public record FmeaAiProfileRequest(
        @NotNull(message = "结构节点不能为空") Long structureId,
        String functionDesc,
        String functionCategory,
        String requirement,
        @Size(max = 32, message = "一次最多保存 32 条特性")
        @Valid List<FmeaAiDraft.Characteristic> characteristics
) {
}
