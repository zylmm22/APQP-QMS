package com.apqp.system.dto;

import java.util.List;

public record LoginResult(
        String tokenName,
        String tokenValue,
        UserProfile user,
        List<String> roles,
        List<String> permissions,
        boolean mustChangePassword
) {
}
