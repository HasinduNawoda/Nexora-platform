package com.nexora.backend.dto;

import java.util.List;

public record RecommendedArticleResponse(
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
        double score,
        List<String> reasons,
        String readingDepth,
        String technicalLevel,
        String mediaFormat
) {
}
