package com.nexora.backend.dto;

public record UserArticleStateResponse(
        Long articleId,
        boolean bookmarked,
        boolean liked,
        boolean dismissed,
        boolean completed
) {
}
