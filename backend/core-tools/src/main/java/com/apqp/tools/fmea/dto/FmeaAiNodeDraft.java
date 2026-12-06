package com.apqp.tools.fmea.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

import java.util.List;

/**
 * 单类型 AI 候选：一轮只返回一种节点，默认 4 条。
 *
 * <p>候选只是草稿，确认后由服务端按类型写入独立分析行；S/O/D 中只有该类型
 * 相关的分值会被使用（后果用 S，原因用 O/D，预防用 O，探测用 D）。</p>
 */
public record FmeaAiNodeDraft(
        String mode,
        Long projectId,
        String type,
        Long structureId,
        String structureName,
        /** 父级上下文摘要，例如“失效模式：阻值偏大”。 */
        String parentLabel,
        List<Candidate> candidates,
        List<String> warnings,
        String model
) {

    public record Candidate(
            @NotBlank(message = "描述不能为空") String description,
            String impactScope,
            @Min(value = 1, message = "严重度范围 1-10")
            @Max(value = 10, message = "严重度范围 1-10") Integer severity,
            @Min(value = 1, message = "频度范围 1-10")
            @Max(value = 10, message = "频度范围 1-10") Integer occurrence,
            @Min(value = 1, message = "探测度范围 1-10")
            @Max(value = 10, message = "探测度范围 1-10") Integer detection,
            String causeCategory,
            String rationale
    ) {
    }
}
