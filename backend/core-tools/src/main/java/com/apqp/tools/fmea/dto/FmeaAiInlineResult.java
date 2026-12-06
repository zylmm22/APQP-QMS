package com.apqp.tools.fmea.dto;

import java.util.List;

/**
 * 原地生成结果：既是统计，也是前端定位和高亮的依据。
 *
 * <p>行节点在画布上按文本分组，不能靠 rowId 唯一映射到节点；{@code labels} 提供
 * FM/FE/FC/PC/DC 的原始文本，前端按精确/前缀匹配找到分组节点。</p>
 */
public record FmeaAiInlineResult(
        FmeaAiInlineLayer layer,
        int created,
        int filled,
        int skipped,
        List<Long> structureIds,
        List<Long> functionStructureIds,
        List<Long> characteristicIds,
        List<Long> rowIds,
        List<String> labels,
        List<String> messages,
        String model
) {
    public FmeaAiInlineResult {
        structureIds = structureIds == null ? List.of() : List.copyOf(structureIds);
        functionStructureIds = functionStructureIds == null
                ? List.of() : List.copyOf(functionStructureIds);
        characteristicIds = characteristicIds == null ? List.of() : List.copyOf(characteristicIds);
        rowIds = rowIds == null ? List.of() : List.copyOf(rowIds);
        labels = labels == null ? List.of() : List.copyOf(labels);
        messages = messages == null ? List.of() : List.copyOf(messages);
    }
}
