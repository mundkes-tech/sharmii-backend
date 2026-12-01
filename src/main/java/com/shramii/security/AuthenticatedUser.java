package com.shramii.security;

import com.shramii.entity.Role;

import java.security.Principal;

public record AuthenticatedUser(
        Long id,
        String email,
        Role role
) implements Principal {

    @Override
    public String getName() {
        return String.valueOf(id);
    }
}
