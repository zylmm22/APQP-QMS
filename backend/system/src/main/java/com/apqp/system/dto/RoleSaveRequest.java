package com.apqp.system.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.List;

public record RoleSaveRequest(
        Long id,
        @NotBlank(message = "角色编码不能为空") String roleCode,
        @NotBlank(message = "角色名称不能为空") String roleName,
        String dataScope,
        Integer sortNo,
        Integer status,
        List<String> permissions
) {
}
