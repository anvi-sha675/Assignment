package com.sanchay.los.model;

import java.time.LocalDateTime;
import java.util.Set;

public record AppUser(
        long userId,
        String userCode,
        String fullName,
        String passwordHash,
        String branchCode,
        boolean active,
        boolean mustChangePassword,
        int failedAttempts,
        LocalDateTime lockedUntil,
        LocalDateTime lastLoginAt,
        Set<Role> roles,
        int version) {

    public AppUser {
        roles = Set.copyOf(roles);
    }

    public boolean hasRole(Role role) {
        return roles.contains(role);
    }
}
