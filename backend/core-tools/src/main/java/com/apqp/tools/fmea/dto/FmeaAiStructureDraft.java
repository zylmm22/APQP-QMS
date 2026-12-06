package com.apqp.tools.fmea.dto;

import java.util.List;

/**
 * 第 2 步结构分析的轻量候选：只生成下一级节点名称，不顺手生成功能/要求。
 *
 * <p>画布菜单把「下级/工序/要素」与「功能」分成两个动作，混在一次生成里会让
 * 新节点的「AI 功能」项直接变成不可用，违背逐层补全的交互。</p>
 */
public record FmeaAiStructureDraft(List<StructureCandidate> nodes) {

    public record StructureCandidate(
            String name,
            String workElementCategory,
            String rationale
    ) {
    }
}
