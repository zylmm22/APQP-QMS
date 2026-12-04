package com.apqp.tools.pfd.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record FlowSaveRequest(
        @NotNull(message = "项目不能为空") Long projectId,
        String code,
        @NotBlank(message = "流程图名称不能为空") String name,
        String pfdMode,
        String description
) {
}
