package com.nexora.backend.dto;

import java.util.List;

public record NewsletterSubscribersPageResponse(
        List<SubscriberItem> items,
        int page,
        int totalPages,
        long totalElements,
        long activeCount
) {
    public record SubscriberItem(
            Long id,
            String email,
            boolean subscribed,
            String source,
            String readerUsername,
            String subscribedAt,
            String unsubscribedAt,
            String createdAt
    ) {
    }
}
