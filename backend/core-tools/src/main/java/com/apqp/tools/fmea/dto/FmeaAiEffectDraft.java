package com.apqp.tools.fmea.dto;

import java.util.List;

/** 失效影响 FE 的轻量候选。 */
public record FmeaAiEffectDraft(List<EffectCandidate> effects) {

    public record EffectCandidate(
            String effectLevel,
            String description,
            String impactScope,
            Integer severity,
            String rationale
    ) {
    }
}
