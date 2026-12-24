package com.nexora.backend.dto;

public record AdminUserSummaryResponse(
        Long id,
        String username,
        String email,
        String avatarUrl,
        String createdAt,
        String lastLoginAt
) {
}
