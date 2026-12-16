package com.nexora.backend.entity;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Append-only behavioral telemetry log for ML training, evaluation, and user vector updates.
 */
@Entity
@Table(
        name = "user_article_interaction",
        indexes = {
                @Index(name = "idx_interaction_user_created", columnList = "user_id, createdAt"),
                @Index(name = "idx_interaction_user_article_type", columnList = "user_id, article_id, eventType"),
                @Index(name = "idx_interaction_article_type", columnList = "article_id, eventType")
        }
)
public class UserArticleInteraction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private ReaderUser user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "article_id", nullable = false)
    private Article article;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private InteractionType eventType;

    private Integer dwellSeconds;

    private Integer scrollPercent;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public ReaderUser getUser() { return user; }
    public void setUser(ReaderUser user) { this.user = user; }

    public Article getArticle() { return article; }
    public void setArticle(Article article) { this.article = article; }

    public InteractionType getEventType() { return eventType; }
    public void setEventType(InteractionType eventType) { this.eventType = eventType; }

    public Integer getDwellSeconds() { return dwellSeconds; }
    public void setDwellSeconds(Integer dwellSeconds) { this.dwellSeconds = dwellSeconds; }

    public Integer getScrollPercent() { return scrollPercent; }
    public void setScrollPercent(Integer scrollPercent) { this.scrollPercent = scrollPercent; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
