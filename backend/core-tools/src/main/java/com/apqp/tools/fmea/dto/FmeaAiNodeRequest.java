package com.apqp.tools.fmea.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * 单类型 AI 推导请求：一轮只生成一种分析节点（失效模式 / 后果 / 原因 / 预防措施 / 探测措施）。
 *
 * <p>与整链推导不同，这里不要求一次补齐 FE+FC+S/O/D；生成的候选由用户勾选后
 * 作为独立分析节点写入，和手工节点共用同一棵分析树。</p>
 */
public record FmeaAiNodeRequest(
        @NotNull(message = "结构节点不能为空") Long structureId,
        /** 上游分析行：推导原因/措施时用来读取失效模式、失效原因等父级上下文。 */
        Long sourceRowId,
        @NotBlank(message = "推导类型不能为空") String kind,
        /** 没有 sourceRowId 时可显式给出失效模式文本。 */
        String failureMode
) {
}
