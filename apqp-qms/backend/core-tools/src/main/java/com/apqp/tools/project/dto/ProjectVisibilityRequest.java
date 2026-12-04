package com.apqp.tools.project.dto;

import jakarta.validation.constraints.NotNull;

public record ProjectVisibilityRequest(@NotNull(message = "请选择是否隐藏") Boolean hidden) {
}
