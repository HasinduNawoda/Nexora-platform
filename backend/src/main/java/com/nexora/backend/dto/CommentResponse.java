package com.nexora.backend.dto;

import java.util.List;

public record CommentResponse(
        Long id,
        Long parentId,
        String replyToUsername,
        String authorUsername,
        String authorRole,
        String body,
        String createdAt,
        boolean canDelete,
        List<CommentResponse> replies
) {
}
