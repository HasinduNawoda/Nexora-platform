package com.nexora.backend.controller;

import com.nexora.backend.dto.RecommendationsResponse;
import com.nexora.backend.service.ArticleIndexingService;
import com.nexora.backend.service.RecommendationRateLimiter;
import com.nexora.backend.service.RecommendationService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class RecommendationController {

    private final RecommendationService recommendationService;
    private final ArticleIndexingService articleIndexingService;
    private final RecommendationRateLimiter rateLimiter;

    public RecommendationController(
            RecommendationService recommendationService,
            ArticleIndexingService articleIndexingService) {
        this(recommendationService, articleIndexingService, null);
    }

    @Autowired
    public RecommendationController(
            RecommendationService recommendationService,
            ArticleIndexingService articleIndexingService,
            ObjectProvider<RecommendationRateLimiter> rateLimiterProvider) {
        this.recommendationService = recommendationService;
        this.articleIndexingService = articleIndexingService;
        this.rateLimiter = rateLimiterProvider != null ? rateLimiterProvider.getIfAvailable() : null;
    }

    @GetMapping("/api/recommendations")
    public ResponseEntity<RecommendationsResponse> getRecommendations(
            Authentication authentication,
            @RequestParam(defaultValue = "12") int limit) {
        if (rateLimiter != null) {
            rateLimiter.checkAllowed(authentication.getName());
        }
        return ResponseEntity.ok(recommendationService.getRecommendations(authentication.getName(), limit));
    }

    @PostMapping("/api/admin/recommendations/reindex")
    public ResponseEntity<Map<String, Integer>> reindexArticles() {
        int indexed = articleIndexingService.backfillPublishedArticles();
        return ResponseEntity.ok(Map.of("indexed", indexed));
    }
}
