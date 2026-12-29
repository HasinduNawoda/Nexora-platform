package com.nexora.backend.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(
        name = "newsletter_sent_article",
        indexes = {
                @Index(name = "idx_nl_sent_article_id", columnList = "articleId", unique = true)
        }
)
public class NewsletterSentArticle {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long articleId;

    @Column(nullable = false)
    private Long campaignId;

    @Column(nullable = false, updatable = false)
    private Instant sentAt = Instant.now();

    public NewsletterSentArticle() {
    }

    public NewsletterSentArticle(Long articleId, Long campaignId) {
        this.articleId = articleId;
        this.campaignId = campaignId;
        this.sentAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getArticleId() { return articleId; }
    public void setArticleId(Long articleId) { this.articleId = articleId; }

    public Long getCampaignId() { return campaignId; }
    public void setCampaignId(Long campaignId) { this.campaignId = campaignId; }

    public Instant getSentAt() { return sentAt; }
    public void setSentAt(Instant sentAt) { this.sentAt = sentAt; }
}
