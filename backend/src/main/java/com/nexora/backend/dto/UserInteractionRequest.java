package com.nexora.backend.dto;

import com.nexora.backend.entity.InteractionType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public class UserInteractionRequest {

    @NotNull(message = "articleId is required")
    @Positive(message = "articleId must be positive")
    private Long articleId;

    @NotNull(message = "eventType is required")
    private InteractionType eventType;

    @Min(value = 0, message = "dwellSeconds must be >= 0")
    @Max(value = 7200, message = "dwellSeconds must be <= 7200")
    private Integer dwellSeconds;

    @Min(value = 0, message = "scrollPercent must be >= 0")
    @Max(value = 100, message = "scrollPercent must be <= 100")
    private Integer scrollPercent;

    public Long getArticleId() { return articleId; }
    public void setArticleId(Long articleId) { this.articleId = articleId; }

    public InteractionType getEventType() { return eventType; }
    public void setEventType(InteractionType eventType) { this.eventType = eventType; }

    public Integer getDwellSeconds() { return dwellSeconds; }
    public void setDwellSeconds(Integer dwellSeconds) { this.dwellSeconds = dwellSeconds; }

    public Integer getScrollPercent() { return scrollPercent; }
    public void setScrollPercent(Integer scrollPercent) { this.scrollPercent = scrollPercent; }
}
