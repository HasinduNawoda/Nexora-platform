package com.nexora.backend.controller;

import com.nexora.backend.dto.BookmarksPageResponse;
import com.nexora.backend.dto.UserArticleStateResponse;
import com.nexora.backend.dto.UserInteractionBatchRequest;
import com.nexora.backend.dto.UserInteractionRequest;
import com.nexora.backend.dto.UserPreferencesRequest;
import com.nexora.backend.dto.UserPreferencesResponse;
import com.nexora.backend.service.UserEventRateLimiter;
import com.nexora.backend.service.UserPersonalizationService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/user")
public class UserController {

    private final UserPersonalizationService personalizationService;
    private final UserEventRateLimiter eventRateLimiter;

    public UserController(
            UserPersonalizationService personalizationService,
            UserEventRateLimiter eventRateLimiter) {
        this.personalizationService = personalizationService;
        this.eventRateLimiter = eventRateLimiter;
    }

    @GetMapping("/preferences")
    public ResponseEntity<UserPreferencesResponse> getPreferences(Authentication authentication) {
        return ResponseEntity.ok(personalizationService.getPreferences(authentication.getName()));
    }

    @PutMapping("/preferences")
    public ResponseEntity<UserPreferencesResponse> updatePreferences(
            Authentication authentication,
            @Valid @RequestBody UserPreferencesRequest request) {
        return ResponseEntity.ok(personalizationService.updatePreferences(authentication.getName(), request));
    }

    @GetMapping("/articles/{articleId}/state")
    public ResponseEntity<UserArticleStateResponse> getArticleState(
            Authentication authentication,
            @PathVariable Long articleId) {
        return ResponseEntity.ok(personalizationService.getArticleState(authentication.getName(), articleId));
    }

    @GetMapping("/bookmarks")
    public ResponseEntity<BookmarksPageResponse> getBookmarks(
            Authentication authentication,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(personalizationService.getBookmarks(authentication.getName(), page, size));
    }

    @PostMapping("/events")
    public ResponseEntity<UserArticleStateResponse> recordEvent(
            Authentication authentication,
            @Valid @RequestBody UserInteractionRequest request) {
        eventRateLimiter.checkAllowed(authentication.getName());
        return ResponseEntity.ok(personalizationService.recordInteraction(authentication.getName(), request));
    }

    @PostMapping("/events/batch")
    public ResponseEntity<Map<String, Integer>> recordEventBatch(
            Authentication authentication,
            @Valid @RequestBody UserInteractionBatchRequest request) {
        eventRateLimiter.checkAllowed(authentication.getName());
        int recorded = personalizationService.recordInteractionBatch(authentication.getName(), request.getEvents());
        return ResponseEntity.ok(Map.of("recorded", recorded));
    }
}
