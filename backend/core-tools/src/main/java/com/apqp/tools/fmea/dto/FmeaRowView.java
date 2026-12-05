package com.apqp.tools.fmea.dto;

import com.apqp.tools.fmea.entity.FmeaAction;
import com.apqp.tools.fmea.entity.FmeaRow;

import java.time.LocalDate;
import java.util.List;

public record FmeaRowView(
        Long id,
        Long structureId,
        Integer seq,
        String feDesc,
        String impactScope,
        String fmDesc,
        String fcDesc,
        String causeCategory,
        String pcDesc,
        String dcDesc,
        Integer severity,
        Integer occurrence,
        Integer detection,
        String ap,
        String decision,
        String decisionNote,
        String charNo,
        String specialSymbol,
        /* 第 6 步：优化 */
        String actionDesc,
        String actionOwner,
        LocalDate actionDue,
        String actionStatus,
        String actionTaken,
        LocalDate actionDoneAt,
        Integer postSeverity,
        Integer postOccurrence,
        Integer postDetection,
        String postAp,
        String remark,
        String source,
        boolean decisionRequired,
        List<FmeaAction> actions
) {
    public static FmeaRowView of(FmeaRow row, List<FmeaAction> actions) {
        return new FmeaRowView(
                row.getId(),
                row.getStructureId(),
                row.getSeq(),
                row.getFeDesc(),
                row.getImpactScope(),
                row.getFmDesc(),
                row.getFcDesc(),
                row.getCauseCategory(),
                row.getPcDesc(),
                row.getDcDesc(),
                row.getSeverity(),
                row.getOccurrence(),
                row.getDetection(),
                row.getAp(),
                row.getDecision(),
                row.getDecisionNote(),
                row.getCharNo(),
                row.getSpecialSymbol(),
                row.getActionDesc(),
                row.getActionOwner(),
                row.getActionDue(),
                row.getActionStatus(),
                row.getActionTaken(),
                row.getActionDoneAt(),
                row.getPostSeverity(),
                row.getPostOccurrence(),
                row.getPostDetection(),
                row.getPostAp(),
                row.getRemark(),
                row.getSource(),
                // AP=高 时必须给出处置决定，不能只写措施
                "H".equals(row.getAp()) && !hasText(row.getDecision()),
                actions);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
