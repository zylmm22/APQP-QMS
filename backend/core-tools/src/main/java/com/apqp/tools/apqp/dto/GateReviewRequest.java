package com.apqp.tools.apqp.dto;

import jakarta.validation.constraints.NotBlank;

public record GateReviewRequest(
        @NotBlank(message = "评审结论不能为空") String decision,
        String comment
) {
}
