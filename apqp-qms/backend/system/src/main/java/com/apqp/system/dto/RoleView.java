package com.apqp.system.dto;

import java.util.List;

public record RoleView(
        Long id,
        String roleCode,
        String roleName,
        String dataScope,
        Integer sortNo,
        Integer status,
        List<String> permissions
) {
}
