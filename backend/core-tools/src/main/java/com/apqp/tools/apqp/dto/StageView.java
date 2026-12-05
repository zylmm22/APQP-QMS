package com.apqp.tools.apqp.dto;

import com.apqp.tools.apqp.entity.ApqpStage;

import java.time.LocalDateTime;
import java.util.List;

public record StageView(
        Long id,
        Integer phase,
        String name,
        String objective,
        String status,
        String gateStatus,
        String gateReviewer,
        LocalDateTime gateReviewedAt,
        String gateComment,
        int totalCount,
        int approvedCount,
        int requiredCount,
        int requiredApprovedCount,
        /** 必选交付物是否全部批准：门径硬性卡点 */
        boolean gateReady,
        List<DeliverableView> deliverables
) {
    public static StageView of(ApqpStage stage, List<DeliverableView> deliverables) {
        int required = 0;
        int requiredApproved = 0;
        int approved = 0;
        for (DeliverableView deliverable : deliverables) {
            boolean isRequired = deliverable.isRequired() != null && deliverable.isRequired() == 1;
            if (isRequired) {
                required++;
            }
            if ("已批准".equals(deliverable.status())) {
                approved++;
                if (isRequired) {
                    requiredApproved++;
                }
            }
        }
        return new StageView(
                stage.getId(),
                stage.getPhase(),
                stage.getName(),
                stage.getObjective(),
                stage.getStatus(),
                stage.getGateStatus(),
                stage.getGateReviewer(),
                stage.getGateReviewedAt(),
                stage.getGateComment(),
                deliverables.size(),
                approved,
                required,
                requiredApproved,
                required == 0 || requiredApproved == required,
                deliverables);
    }
}
