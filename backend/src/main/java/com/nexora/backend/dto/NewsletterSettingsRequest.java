package com.nexora.backend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public class NewsletterSettingsRequest {

    private boolean autoSendEnabled;

    @Min(value = 0, message = "Hour must be between 0 and 23")
    @Max(value = 23, message = "Hour must be between 0 and 23")
    private int autoSendHour = 20;

    @Min(value = 0, message = "Minute must be between 0 and 59")
    @Max(value = 59, message = "Minute must be between 0 and 59")
    private int autoSendMinute = 0;

    @Size(max = 64, message = "Timezone is too long")
    private String autoSendTimezone = "Asia/Colombo";

    public boolean isAutoSendEnabled() { return autoSendEnabled; }
    public void setAutoSendEnabled(boolean autoSendEnabled) { this.autoSendEnabled = autoSendEnabled; }

    public int getAutoSendHour() { return autoSendHour; }
    public void setAutoSendHour(int autoSendHour) { this.autoSendHour = autoSendHour; }

    public int getAutoSendMinute() { return autoSendMinute; }
    public void setAutoSendMinute(int autoSendMinute) { this.autoSendMinute = autoSendMinute; }

    public String getAutoSendTimezone() { return autoSendTimezone; }
    public void setAutoSendTimezone(String autoSendTimezone) { this.autoSendTimezone = autoSendTimezone; }
}
