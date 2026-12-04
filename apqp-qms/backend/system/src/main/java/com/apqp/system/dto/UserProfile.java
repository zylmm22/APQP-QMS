package com.apqp.system.dto;

import java.util.List;

public record UserProfile(
        Long id,
        String username,
        String displayName,
        Long deptId,
        String deptName,
        Integer status,
        List<String> roles,
        List<String> permissions
) {
}
