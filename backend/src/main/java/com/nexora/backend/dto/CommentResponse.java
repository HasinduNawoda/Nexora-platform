package com.nexora.backend.dto;

public record CommentResponse(
        Long id,
        String authorUsername,
        String authorRole,
        String body,
        String createdAt,
        boolean canDelete
) {
}
