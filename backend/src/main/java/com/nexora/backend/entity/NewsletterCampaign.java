package com.nexora.backend.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "newsletter_campaign")
public class NewsletterCampaign {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 220)
    private String subject;

    @Column(columnDefinition = "TEXT")
    private String leadSummary;

    @Column(nullable = false, length = 20)
    private String mode = "MANUAL";

    @Column(nullable = false)
    private int articleCount;

    @Column(nullable = false)
    private int recipientCount;

    @Column(nullable = false)
    private int sentCount;

    @Column(nullable = false)
    private int failedCount;

    @Column(nullable = false, length = 24)
    private String status = "SENDING";

    @Column(length = 500)
    private String errorSummary;

    @Column(nullable = false, updatable = false)
    private Instant sentAt = Instant.now();

    @PrePersist
    protected void onCreate() {
        if (sentAt == null) {
            sentAt = Instant.now();
        }
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }

    public String getLeadSummary() { return leadSummary; }
    public void setLeadSummary(String leadSummary) { this.leadSummary = leadSummary; }

    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }

    public int getArticleCount() { return articleCount; }
    public void setArticleCount(int articleCount) { this.articleCount = articleCount; }

    public int getRecipientCount() { return recipientCount; }
    public void setRecipientCount(int recipientCount) { this.recipientCount = recipientCount; }

    public int getSentCount() { return sentCount; }
    public void setSentCount(int sentCount) { this.sentCount = sentCount; }

    public int getFailedCount() { return failedCount; }
    public void setFailedCount(int failedCount) { this.failedCount = failedCount; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getErrorSummary() { return errorSummary; }
    public void setErrorSummary(String errorSummary) { this.errorSummary = errorSummary; }

    public Instant getSentAt() { return sentAt; }
    public void setSentAt(Instant sentAt) { this.sentAt = sentAt; }
}
