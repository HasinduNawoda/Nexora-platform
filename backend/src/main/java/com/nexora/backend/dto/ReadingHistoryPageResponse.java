package com.nexora.backend.dto;

import java.util.List;

public record ReadingHistoryPageResponse(
        List<ReadingHistoryItemResponse> items,
        int page,
        int totalPages,
        long totalElements
) {}
