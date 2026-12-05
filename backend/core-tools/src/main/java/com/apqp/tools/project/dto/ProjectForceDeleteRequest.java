package com.apqp.tools.project.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 管理员强制删除项目：必须输入项目编号；原因可选，但会写入审计。 */
public record ProjectForceDeleteRequest(
        @NotBlank(message = "请输入项目编号确认删除") String confirmCode,
        @Size(max = 500, message = "删除原因不能超过 500 个字符") String reason
) {
}
