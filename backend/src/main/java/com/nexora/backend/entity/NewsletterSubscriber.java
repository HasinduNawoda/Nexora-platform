package com.nexora.backend.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(
        name = "newsletter_subscriber",
        indexes = {
                @Index(name = "idx_newsletter_email_norm", columnList = "emailNormalized", unique = true),
                @Index(name = "idx_newsletter_unsub_token", columnList = "unsubscribeToken", unique = true),
                @Index(name = "idx_newsletter_reader_user", columnList = "reader_user_id")
        }
)
public class NewsletterSubscriber {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String email;

    @Column(nullable = false, unique = true, length = 120)
    private String emailNormalized;

    @Column(nullable = false)
    private boolean subscribed = true;

    @Column(nullable = false, length = 32)
    private String source = "FOLLOW_MODAL";

    @Column(nullable = false, unique = true, length = 64)
    private String unsubscribeToken;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reader_user_id")
    private ReaderUser readerUser;

    private Instant subscribedAt;

    private Instant unsubscribedAt;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        if (updatedAt == null) {
            updatedAt = now;
        }
        if (subscribed && subscribedAt == null) {
            subscribedAt = now;
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getEmailNormalized() { return emailNormalized; }
    public void setEmailNormalized(String emailNormalized) { this.emailNormalized = emailNormalized; }

    public boolean isSubscribed() { return subscribed; }
    public void setSubscribed(boolean subscribed) { this.subscribed = subscribed; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }

    public String getUnsubscribeToken() { return unsubscribeToken; }
    public void setUnsubscribeToken(String unsubscribeToken) { this.unsubscribeToken = unsubscribeToken; }

    public ReaderUser getReaderUser() { return readerUser; }
    public void setReaderUser(ReaderUser readerUser) { this.readerUser = readerUser; }

    public Instant getSubscribedAt() { return subscribedAt; }
    public void setSubscribedAt(Instant subscribedAt) { this.subscribedAt = subscribedAt; }

    public Instant getUnsubscribedAt() { return unsubscribedAt; }
    public void setUnsubscribedAt(Instant unsubscribedAt) { this.unsubscribedAt = unsubscribedAt; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
