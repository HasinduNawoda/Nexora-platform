package com.nexora.backend.security;

/**
 * Canonical role names and Spring Security authority strings used across JWT claims,
 * filters, and endpoint authorization rules.
 */
public final class SecurityRoles {

    public static final String ADMIN = "ADMIN";
    public static final String USER = "USER";

    public static final String ROLE_ADMIN = "ROLE_" + ADMIN;
    public static final String ROLE_USER = "ROLE_" + USER;

    private SecurityRoles() {
    }

    public static boolean isValidRole(String role) {
        return ADMIN.equals(role) || USER.equals(role);
    }
}
