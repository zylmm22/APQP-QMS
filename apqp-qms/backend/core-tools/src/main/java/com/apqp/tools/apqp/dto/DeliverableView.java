package com.apqp.tools.apqp.dto;

import com.apqp.tools.apqp.entity.ApqpDeliverable;

import java.time.LocalDateTime;

/**
 * 交付物视图。
 *
 * @param data        表单数据（fields / tables / sign）
 * @param formRev     当前数据所用的表单模板版本
 * @param formAvailable 是否已配置表单模板（否则前端回退到纯文本编辑）
 * @param filled      必填项已完成数
 * @param requiredTotal 必填项总数
 * @param percent     表单完整度
 * @param missing     未完成的必填项
 */
public record DeliverableView(
        Long id,
        String code,
        String name,
        String owner,
        Integer isRequired,
        String status,
        String version,
        String content,
        Object data,
        String formRev,
        boolean formAvailable,
        int filled,
        int requiredTotal,
        int percent,
        java.util.List<String> missing,
        String submittedBy,
        LocalDateTime submittedAt,
        String approvedBy,
        LocalDateTime approvedAt,
        String rejectedBy,
        LocalDateTime rejectedAt,
        String rejectReason
) {
    public static DeliverableView of(ApqpDeliverable deliverable) {
        return new DeliverableView(
                deliverable.getId(),
                deliverable.getCode(),
                deliverable.getName(),
                deliverable.getOwner(),
                deliverable.getIsRequired(),
                deliverable.getStatus(),
                deliverable.getVersion(),
                deliverable.getContent(),
                null, deliverable.getFormRev(), false,
                0, 0, 0, java.util.List.of(),
                deliverable.getSubmittedBy(),
                deliverable.getSubmittedAt(),
                deliverable.getApprovedBy(),
                deliverable.getApprovedAt(),
                deliverable.getRejectedBy(),
                deliverable.getRejectedAt(),
                deliverable.getRejectReason());
    }

    public static DeliverableView of(ApqpDeliverable deliverable, Object data,
                                     boolean formAvailable, int filled, int requiredTotal,
                                     int percent, java.util.List<String> missing) {
        return new DeliverableView(
                deliverable.getId(),
                deliverable.getCode(),
                deliverable.getName(),
                deliverable.getOwner(),
                deliverable.getIsRequired(),
                deliverable.getStatus(),
                deliverable.getVersion(),
                deliverable.getContent(),
                data,
                deliverable.getFormRev(),
                formAvailable,
                filled, requiredTotal, percent, missing,
                deliverable.getSubmittedBy(),
                deliverable.getSubmittedAt(),
                deliverable.getApprovedBy(),
                deliverable.getApprovedAt(),
                deliverable.getRejectedBy(),
                deliverable.getRejectedAt(),
                deliverable.getRejectReason());
    }
}
