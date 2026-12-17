package com.nexora.backend.dto;

import java.util.List;

public record UserCommentsPageResponse(
        List<UserCommentActivityResponse> items,
        int page,
        int totalPages,
        long totalElements
) {}
