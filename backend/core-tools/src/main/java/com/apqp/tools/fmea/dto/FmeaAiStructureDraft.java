package com.apqp.tools.fmea.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.List;

/** 结构层 AI 候选：每轮生成 4 个下一级结构节点。 */
public record FmeaAiStructureDraft(
        String mode,
        Long projectId,
        String type,
        Long structureId,
        String structureName,
        /** 本轮生成的子节点类型：过程步骤 / 工作要素 / 子系统 / 零件 / 特性。 */
        String childNodeType,
        List<Candidate> candidates,
        List<String> warnings,
        String model
) {

    public record Candidate(
            @NotBlank(message = "名称不能为空") String name,
            /** 工作要素的 4M 分类：人 / 机 / 料 / 法 / 环；其他结构节点为空。 */
            String category,
            String rationale
    ) {
    }
}
