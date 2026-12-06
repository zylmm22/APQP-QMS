package com.apqp.tools.fmea.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * 结构层 AI 推导请求：在选中节点下生成下一级结构。
 *
 * <ul>
 *   <li>structureChild：DFMEA 下级（系统→子系统→零件→特性）</li>
 *   <li>processStep：PFMEA 工序（过程项→过程步骤）</li>
 *   <li>workElement：PFMEA 要素（过程步骤→工作要素）</li>
 * </ul>
 */
public record FmeaAiStructureRequest(
        @NotNull(message = "结构节点不能为空") Long structureId,
        @NotBlank(message = "推导类型不能为空") String kind
) {
}
