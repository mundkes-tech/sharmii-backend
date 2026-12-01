package com.shramii.security;

import com.shramii.entity.Role;

public record AuthenticatedUser(
        Long id,
        String email,
        Role role
) {
}
