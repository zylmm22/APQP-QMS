package com.apqp.tools.migration.dto;

import java.util.List;

/**
 * 迁移报告：按实体统计写入 / 跳过 / 失败，并列出未映射的旧表。
 */
public record ImportReport(
        String source,
        int projects,
        int processSteps,
        int fmeaHeaders,
        int fmeaStructures,
        int fmeaRows,
        int controlPlans,
        int cpRows,
        int spcMeasurements,
        int spcSubgroups,
        int msaStudies,
        List<String> warnings,
        List<String> skippedTables
) {
}
