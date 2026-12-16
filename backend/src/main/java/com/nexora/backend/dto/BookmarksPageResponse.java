package com.nexora.backend.dto;

import java.util.List;

public record BookmarksPageResponse(
        List<BookmarkedArticleResponse> items,
        int page,
        int totalPages,
        long totalElements
) {
}
