package com.shramii.dto;

import com.shramii.entity.Role;

public record AuthResponse(
        String token,
        String tokenType,
        long expiresInMs,
        Role role
) {

    public static AuthResponse bearer(String token, long expiresInMs, Role role) {
        return new AuthResponse(token, "Bearer", expiresInMs, role);
    }
}
