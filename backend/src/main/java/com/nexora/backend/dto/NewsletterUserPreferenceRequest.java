package com.nexora.backend.dto;

public class NewsletterUserPreferenceRequest {

    private boolean subscribed;

    public boolean isSubscribed() { return subscribed; }
    public void setSubscribed(boolean subscribed) { this.subscribed = subscribed; }
}
