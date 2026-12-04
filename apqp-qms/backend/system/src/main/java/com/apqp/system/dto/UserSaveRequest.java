package com.apqp.system.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public record UserSaveRequest(
        Long id,
        @NotBlank(message = "用户名不能为空")
        @Size(max = 64, message = "用户名不能超过 64 个字符")
        String username,
        String password,
        @NotBlank(message = "姓名不能为空")
        String displayName,
        Long deptId,
        String email,
        String phone,
        Integer status,
        List<Long> roleIds
) {
}
