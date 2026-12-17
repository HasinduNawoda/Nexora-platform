package com.nexora.backend.dto;

public record FeedSettingsResponse(
        boolean emaWidgetEnabled,
        boolean highlightAskEnabled,
        String readingFontSize,
        long dismissedCount
) {}
