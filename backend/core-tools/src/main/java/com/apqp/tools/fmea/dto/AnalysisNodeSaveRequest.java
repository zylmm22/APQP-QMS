package com.apqp.tools.fmea.dto;

import java.time.LocalDate;

/** 专用节点弹窗的局部保存请求；只写当前节点字段，不强迫补齐整条分析行。 */
public record AnalysisNodeSaveRequest(
        Long structureId,
        Long sourceRowId,
        String kind,
        String description,
        Integer severity,
        Integer occurrence,
        Integer detection,
        String impactScope,
        String causeCategory,
        String actionDesc,
        String actionOwner,
        LocalDate actionDue,
        String actionStatus,
        LocalDate actionDoneAt,
        String actionTaken,
        Integer postSeverity,
        Integer postOccurrence,
        Integer postDetection,
        String decision,
        String decisionNote
) {
}
