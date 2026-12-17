package com.nexora.backend.dto;

import java.util.List;

public record BookmarkedArticleResponse(
        Long id,
        String title,
        String slug,
        String excerpt,
        String author,
        String date,
        String readTime,
        Long views,
        Long commentCount,
        String imagePath,
        List<String> categories,
        String bookmarkedAt
) {
}
