package com.apqp.tools.fmea.dto;

/**
 * 第 1 步「规划和准备」与第 7 步「结果文件」的表头字段。
 *
 * <p>5T 里 InTent 落在 {@code title}，Task 落在 {@code planTask}。</p>
 */
public record FmeaPlanRequest(
        String title,
        String planTeam,
        String planScope,
        String planSchedule,
        String planTools,
        String planTask,
        String summary
) {
}
