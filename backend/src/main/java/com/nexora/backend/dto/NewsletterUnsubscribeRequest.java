package com.nexora.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class NewsletterUnsubscribeRequest {

    @NotBlank(message = "Unsubscribe token is required")
    @Size(max = 100, message = "Invalid unsubscribe token")
    private String token;

    public String getToken() { return token; }
    public void setToken(String token) { this.token = token; }
}
