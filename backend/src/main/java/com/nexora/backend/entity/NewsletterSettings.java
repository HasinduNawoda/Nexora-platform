package com.nexora.backend.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "newsletter_settings")
public class NewsletterSettings {

    public static final long SINGLE_ROW_ID = 1L;

    @Id
    private Long id = SINGLE_ROW_ID;

    @Column(nullable = false)
    private boolean autoSendEnabled = false;

    @Column(nullable = false)
    private int autoSendHour = 20;

    @Column(nullable = false)
    private int autoSendMinute = 0;

    @Column(nullable = false, length = 64)
    private String autoSendTimezone = "Asia/Colombo";

    @Column(nullable = false)
    private LocalDate autoBaselineDate = LocalDate.now();

    private LocalDate lastAutoAttemptDate;

    @Column(nullable = false)
    private Instant updatedAt = Instant.now();

    @PrePersist
    @PreUpdate
    protected void touch() {
        updatedAt = Instant.now();
        if (autoBaselineDate == null) {
            autoBaselineDate = LocalDate.now();
        }
        if (autoSendTimezone == null || autoSendTimezone.isBlank()) {
            autoSendTimezone = "Asia/Colombo";
        }
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public boolean isAutoSendEnabled() { return autoSendEnabled; }
    public void setAutoSendEnabled(boolean autoSendEnabled) { this.autoSendEnabled = autoSendEnabled; }

    public int getAutoSendHour() { return autoSendHour; }
    public void setAutoSendHour(int autoSendHour) { this.autoSendHour = autoSendHour; }

    public int getAutoSendMinute() { return autoSendMinute; }
    public void setAutoSendMinute(int autoSendMinute) { this.autoSendMinute = autoSendMinute; }

    public String getAutoSendTimezone() { return autoSendTimezone; }
    public void setAutoSendTimezone(String autoSendTimezone) { this.autoSendTimezone = autoSendTimezone; }

    public LocalDate getAutoBaselineDate() { return autoBaselineDate; }
    public void setAutoBaselineDate(LocalDate autoBaselineDate) { this.autoBaselineDate = autoBaselineDate; }

    public LocalDate getLastAutoAttemptDate() { return lastAutoAttemptDate; }
    public void setLastAutoAttemptDate(LocalDate lastAutoAttemptDate) { this.lastAutoAttemptDate = lastAutoAttemptDate; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
