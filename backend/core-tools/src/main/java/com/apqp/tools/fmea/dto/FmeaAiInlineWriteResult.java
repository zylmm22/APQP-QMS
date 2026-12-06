package com.apqp.tools.fmea.dto;

import java.util.List;

/**
 * 原地写入的事务结果。FmeaService 返回它，FmeaAiService 再补上 layer/model。
 */
public record FmeaAiInlineWriteResult(
        int created,
        int filled,
        int skipped,
        List<Long> structureIds,
        List<Long> functionStructureIds,
        List<Long> characteristicIds,
        List<Long> rowIds,
        List<String> labels,
        List<String> messages
) {
    public FmeaAiInlineWriteResult {
        structureIds = structureIds == null ? List.of() : List.copyOf(structureIds);
        functionStructureIds = functionStructureIds == null
                ? List.of() : List.copyOf(functionStructureIds);
        characteristicIds = characteristicIds == null ? List.of() : List.copyOf(characteristicIds);
        rowIds = rowIds == null ? List.of() : List.copyOf(rowIds);
        labels = labels == null ? List.of() : List.copyOf(labels);
        messages = messages == null ? List.of() : List.copyOf(messages);
    }

    public static FmeaAiInlineWriteResult empty() {
        return new FmeaAiInlineWriteResult(0, 0, 0, null, null, null, null, null, null);
    }
}
