package com.fixflow.read.security;

import com.fixflow.contracts.model.Role;

import java.util.UUID;

/**
 * Identity and role extracted from the caller's validated JWT.
 */
public record AuthenticatedUser(UUID userId, String username, Role role) {

    public boolean isManager() {
        return role == Role.MANAGER;
    }
}
