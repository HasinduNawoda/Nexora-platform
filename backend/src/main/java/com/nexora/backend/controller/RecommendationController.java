package com.nexora.backend.controller;

import com.nexora.backend.dto.RecommendationsResponse;
import com.nexora.backend.service.ArticleIndexingService;
import com.nexora.backend.service.RecommendationService;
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

    public RecommendationController(
            RecommendationService recommendationService,
            ArticleIndexingService articleIndexingService) {
        this.recommendationService = recommendationService;
        this.articleIndexingService = articleIndexingService;
    }

    @GetMapping("/api/recommendations")
    public ResponseEntity<RecommendationsResponse> getRecommendations(
            Authentication authentication,
            @RequestParam(defaultValue = "12") int limit) {
        return ResponseEntity.ok(recommendationService.getRecommendations(authentication.getName(), limit));
    }

    @PostMapping("/api/admin/recommendations/reindex")
    public ResponseEntity<Map<String, Integer>> reindexArticles() {
        int indexed = articleIndexingService.backfillPublishedArticles();
        return ResponseEntity.ok(Map.of("indexed", indexed));
    }
}
