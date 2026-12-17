package com.nexora.backend.dto;

import java.util.List;

public record ReadingHistoryItemResponse(
        Long id,
        String title,
        String slug,
        String excerpt,
        String author,
        String date,
        String readTime,
        long views,
        Long commentCount,
        String imagePath,
        List<String> categories,
        String lastEventType,
        boolean completed,
        Integer scrollPercent,
        Integer dwellSeconds,
        String lastInteractedAt
) {}
