package com.nexora.backend.dto;

import java.util.List;

public record NewsletterDashboardResponse(
        boolean gmailConnected,
        String gmailEmail,
        long activeSubscribers,
        SettingsDto settings,
        List<DigestArticleItem> queuedArticles,
        List<DigestArticleItem> recentPublishedArticles,
        List<CampaignDto> campaigns,
        String defaultSubject
) {
    public record SettingsDto(
            boolean autoSendEnabled,
            int autoSendHour,
            int autoSendMinute,
            String autoSendTimezone,
            String autoBaselineDate,
            String lastAutoAttemptDate
    ) {
    }

    public record DigestArticleItem(
            Long id,
            String title,
            String slug,
            String excerpt,
            String imagePath,
            String date,
            boolean alreadySent
    ) {
    }

    public record CampaignDto(
            Long id,
            String subject,
            String mode,
            int articleCount,
            int recipientCount,
            int sentCount,
            int failedCount,
            String status,
            String errorSummary,
            String sentAt
    ) {
    }
}
