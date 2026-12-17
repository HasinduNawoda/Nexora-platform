package com.nexora.backend.dto;

public record UserCommentActivityResponse(
        Long id,
        Long articleId,
        String articleTitle,
        String articleSlug,
        String body,
        String createdAt
) {}
