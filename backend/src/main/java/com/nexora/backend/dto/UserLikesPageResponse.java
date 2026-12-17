package com.nexora.backend.dto;

import java.util.List;

public record UserLikesPageResponse(
        List<LikedArticleResponse> items,
        int page,
        int totalPages,
        long totalElements
) {}
