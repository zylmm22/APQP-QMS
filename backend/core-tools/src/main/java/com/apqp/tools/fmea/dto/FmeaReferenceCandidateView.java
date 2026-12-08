package com.apqp.tools.fmea.dto;

import java.util.List;

/** 「添加失效原因 / 关联失效后果」弹窗的候选行。 */
public record FmeaReferenceCandidateView(
        String scope,
        String targetKind,
        Long targetRowId,
        Long targetStructureId,
        String targetStructureName,
        String targetStepName,
        String targetCategory,
        String failureDesc,
        String feDesc,
        Integer severity,
        Integer occurrence,
        Integer detection,
        List<String> pcDescs,
        List<String> dcDescs,
        boolean alreadyLinked
) {
}
