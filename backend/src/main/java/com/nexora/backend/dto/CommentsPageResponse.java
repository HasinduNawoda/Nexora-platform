package com.nexora.backend.dto;

import java.util.List;

public record CommentsPageResponse(
        List<CommentResponse> items,
        int page,
        int totalPages,
        long totalElements,
        long totalComments
) {
}
