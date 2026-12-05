package com.apqp.tools.fmea.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

/**
 * 一条失效链的完整录入：失效分析（FE/FM/FC）→ 风险分析（PC/DC/S/O/D）→
 * 优化（建议措施与措施后重评）→ 处置决定。
 *
 * <p>措施后的 S/O/D 可空：填全三项才重查 AP，否则保留空值。</p>
 */
public record FmeaRowSaveRequest(
        @NotNull(message = "结构节点不能为空") Long structureId,
        String feDesc,
        String impactScope,
        String fmDesc,
        @NotBlank(message = "失效原因不能为空") String fcDesc,
        String causeCategory,
        String pcDesc,
        String dcDesc,
        @NotNull(message = "严重度不能为空")
        @Min(value = 1, message = "严重度范围 1-10") @Max(value = 10, message = "严重度范围 1-10") Integer severity,
        @NotNull(message = "频度不能为空")
        @Min(value = 1, message = "频度范围 1-10") @Max(value = 10, message = "频度范围 1-10") Integer occurrence,
        @NotNull(message = "探测度不能为空")
        @Min(value = 1, message = "探测度范围 1-10") @Max(value = 10, message = "探测度范围 1-10") Integer detection,
        String decision,
        String decisionNote,
        String charNo,
        String specialSymbol,
        /* ---------------- 第 6 步：优化 ---------------- */
        String actionDesc,
        String actionOwner,
        LocalDate actionDue,
        /** 未开始 / 进行中 / 已完成 / 已取消 */
        String actionStatus,
        String actionTaken,
        LocalDate actionDoneAt,
        @Min(value = 1, message = "措施后严重度范围 1-10") @Max(value = 10, message = "措施后严重度范围 1-10")
        Integer postSeverity,
        @Min(value = 1, message = "措施后频度范围 1-10") @Max(value = 10, message = "措施后频度范围 1-10")
        Integer postOccurrence,
        @Min(value = 1, message = "措施后探测度范围 1-10") @Max(value = 10, message = "措施后探测度范围 1-10")
        Integer postDetection,
        String remark
) {
    public FmeaRowSaveRequest(Long structureId, String feDesc, String fmDesc, String fcDesc,
                              String pcDesc, String dcDesc, Integer severity, Integer occurrence,
                              Integer detection, String decision, String decisionNote, String charNo,
                              String specialSymbol, String actionDesc, String actionOwner,
                              LocalDate actionDue, String actionStatus, String actionTaken,
                              LocalDate actionDoneAt, Integer postSeverity, Integer postOccurrence,
                              Integer postDetection, String remark) {
        this(structureId, feDesc, null, fmDesc, fcDesc, null, pcDesc, dcDesc, severity, occurrence,
                detection, decision, decisionNote, charNo, specialSymbol, actionDesc, actionOwner,
                actionDue, actionStatus, actionTaken, actionDoneAt, postSeverity, postOccurrence,
                postDetection, remark);
    }
}
