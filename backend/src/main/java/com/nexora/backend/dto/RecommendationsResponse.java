package com.nexora.backend.dto;

import java.util.List;

public record RecommendationsResponse(
        List<RecommendedArticleResponse> items,
        String modelVersion,
        boolean fallbackUsed,
        boolean onboardingCompleted
) {
}
