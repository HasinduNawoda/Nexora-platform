package com.nexora.backend.entity;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Materialized per-(user, article) state for O(1) UI status lookups (bookmarks, likes, dismissals)
 * separated from the append-only {@link UserArticleInteraction} ML telemetry stream.
 */
@Entity
@Table(
        name = "user_article_state",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_user_article_state", columnNames = {"user_id", "article_id"})
        },
        indexes = {
                @Index(name = "idx_user_state_bookmarked", columnList = "user_id, bookmarked, updatedAt"),
                @Index(name = "idx_user_state_dismissed", columnList = "user_id, dismissed")
        }
)
public class UserArticleState {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private ReaderUser user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "article_id", nullable = false)
    private Article article;

    @Column(nullable = false)
    private boolean bookmarked = false;

    @Column(nullable = false)
    private boolean liked = false;

    @Column(nullable = false)
    private boolean dismissed = false;

    @Column(nullable = false)
    private boolean completed = false;

    @Column(nullable = false)
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    protected void touch() {
        updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public ReaderUser getUser() { return user; }
    public void setUser(ReaderUser user) { this.user = user; }

    public Article getArticle() { return article; }
    public void setArticle(Article article) { this.article = article; }

    public boolean isBookmarked() { return bookmarked; }
    public void setBookmarked(boolean bookmarked) { this.bookmarked = bookmarked; }

    public boolean isLiked() { return liked; }
    public void setLiked(boolean liked) { this.liked = liked; }

    public boolean isDismissed() { return dismissed; }
    public void setDismissed(boolean dismissed) { this.dismissed = dismissed; }

    public boolean isCompleted() { return completed; }
    public void setCompleted(boolean completed) { this.completed = completed; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
