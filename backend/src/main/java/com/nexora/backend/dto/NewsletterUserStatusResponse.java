package com.nexora.backend.dto;

public record NewsletterUserStatusResponse(
        boolean subscribed,
        String email,
        boolean hasEmail
) {
}
