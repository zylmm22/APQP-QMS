package com.apqp.tools.pfd.dto;

import jakarta.validation.constraints.NotNull;

public record StepPositionRequest(
        @NotNull(message = "X 坐标不能为空") Integer posX,
        @NotNull(message = "Y 坐标不能为空") Integer posY
) {
}
