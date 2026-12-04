package com.apqp.tools.apqp.dto;

import java.util.List;

public record ProjectOverview(
        Long projectId,
        Integer currentPhase,
        /** 已完成阶段的最后一个 phase；全部未完成时为 1 */
        int overallProgress,
        int totalDeliverables,
        int approvedDeliverables,
        int pendingReviewDeliverables,
        List<StageView> stages
) {
}
