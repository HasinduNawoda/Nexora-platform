package com.nexora.backend.dto;

public record UserProfileResponse(
        String username,
        String email,
        String avatarUrl,
        String createdAt
) {}
