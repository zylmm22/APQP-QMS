package com.apqp.tools.fmea.dto;

import java.util.List;

/**
 * 预防/探测措施的轻量候选。
 *
 * <p>PC 的 score 是频度 O，DC 的 score 是探测度 D；两者写入同一行时
 * 只更新各自字段，另一侧的评分保持不变。</p>
 */
public record FmeaAiControlDraft(List<ControlCandidate> controls) {

    public record ControlCandidate(
            String description,
            Integer score,
            String rationale
    ) {
    }
}
