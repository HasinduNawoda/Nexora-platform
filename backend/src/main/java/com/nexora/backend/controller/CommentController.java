package com.nexora.backend.controller;

import com.nexora.backend.dto.CommentResponse;
import com.nexora.backend.dto.CommentsPageResponse;
import com.nexora.backend.dto.CreateCommentRequest;
import com.nexora.backend.service.CommentRateLimiter;
import com.nexora.backend.service.CommentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/articles/{slug}/comments")
public class CommentController {

    private final CommentService commentService;
    private final CommentRateLimiter rateLimiter;

    public CommentController(CommentService commentService, CommentRateLimiter rateLimiter) {
        this.commentService = commentService;
        this.rateLimiter = rateLimiter;
    }

    @GetMapping
    public ResponseEntity<CommentsPageResponse> getComments(
            @PathVariable String slug,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Authentication authentication) {
        return ResponseEntity.ok(commentService.getComments(slug, page, size, authentication));
    }

    @PostMapping
    public ResponseEntity<CommentResponse> addComment(
            @PathVariable String slug,
            @Valid @RequestBody CreateCommentRequest request,
            Authentication authentication) {
        rateLimiter.checkAllowed(authentication.getName());
        CommentResponse created = commentService.addComment(slug, request.getBody(), request.getParentId(), authentication);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @DeleteMapping("/{commentId}")
    public ResponseEntity<Map<String, Long>> deleteComment(
            @PathVariable String slug,
            @PathVariable Long commentId,
            Authentication authentication) {
        long remaining = commentService.deleteComment(slug, commentId, authentication);
        return ResponseEntity.ok(Map.of("commentCount", remaining));
    }
}
