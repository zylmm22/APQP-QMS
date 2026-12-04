package com.apqp.tools.cp.dto;

import java.util.List;

/**
 * CP 自动映射结果：新增 / 更新 / 跳过（人工覆盖）三类的数量与明细。
 */
public record CpGenerateResult(
        int inserted,
        int updated,
        int skipped,
        List<String> insertedItems,
        List<String> updatedItems,
        List<String> skippedItems
) {
}
