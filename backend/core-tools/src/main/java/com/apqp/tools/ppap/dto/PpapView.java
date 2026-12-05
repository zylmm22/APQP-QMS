package com.apqp.tools.ppap.dto;

import com.apqp.tools.ppap.entity.PpapElement;
import com.apqp.tools.ppap.entity.PpapSubmission;

import java.util.List;

/**
 * PPAP 视图：提交信息 + 要素清单 + 当前等级下仍缺的必交项。
 */
public record PpapView(
        PpapSubmission submission,
        List<PpapElement> elements,
        int requiredCount,
        int completedCount,
        List<String> missing,
        boolean ready
) {
}
