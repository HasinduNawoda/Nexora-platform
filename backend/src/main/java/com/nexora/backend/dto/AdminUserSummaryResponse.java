package com.nexora.backend.dto;

public record AdminUserSummaryResponse(
        Long id,
        String username,
        String email,
        String avatarUrl,
        boolean followed,
        String createdAt,
        String lastLoginAt
) {
}
