package com.apqp.tools.fmea.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 原地生成请求：选中哪个节点、生成哪一层、以及节点上的上下文。
 *
 * <p>{@code rowId} 是 FM/FC 节点的样本分析行；画布把同一 FM/FC 的多行合成了一个节点，
 * 后端必须以样本行回查原始文本，不能直接用带 {@code (S:7)} 后缀的节点 label。</p>
 */
public record FmeaAiInlineRequest(
        @NotNull(message = "结构节点不能为空") Long structureId,
        @NotNull(message = "生成层级不能为空") FmeaAiInlineLayer layer,
        String nodeKind,
        Long rowId,
        String label
) {
}
