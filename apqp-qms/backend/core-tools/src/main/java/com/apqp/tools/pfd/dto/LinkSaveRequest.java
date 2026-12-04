package com.apqp.tools.pfd.dto;

import jakarta.validation.constraints.NotNull;

public record LinkSaveRequest(
        @NotNull(message = "起始工序不能为空") Long sourceStepId,
        @NotNull(message = "目标工序不能为空") Long targetStepId,
        String label
) {
}
