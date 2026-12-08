package com.apqp.tools.fmea.dto;

import java.util.List;

/** AI 推荐失效原因：只预览，不落库；确认后由 applyAiCauses 原子写入要素失效 + 引用。 */
public record FmeaAiCauseDraft(
        List<Candidate> candidates,
        List<String> warnings,
        String model
) {
    public record Candidate(
            String description,
            String causeCategory,
            Integer occurrence,
            Integer detection,
            String pcDesc,
            String dcDesc,
            Long targetElementStructureId,
            String targetElementName,
            String rationale
    ) {
    }
}
