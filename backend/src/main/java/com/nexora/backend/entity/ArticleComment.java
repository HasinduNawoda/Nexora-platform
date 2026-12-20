package com.nexora.backend.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(
        name = "article_comment",
        indexes = {
                @Index(name = "idx_comment_article_created", columnList = "article_id, createdAt"),
                @Index(name = "idx_comment_user_created", columnList = "user_id, createdAt"),
                @Index(name = "idx_comment_parent_created", columnList = "parent_id, createdAt")
        }
)
public class ArticleComment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "article_id", nullable = false)
    private Article article;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_id")
    private ArticleComment parentComment;

    @JsonIgnore
    @OneToMany(mappedBy = "parentComment", cascade = CascadeType.REMOVE, orphanRemoval = true)
    private List<ArticleComment> replies = new ArrayList<>();

    @Column(length = 50)
    private String replyToUsername;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private ReaderUser readerUser;

    @Column(nullable = false, length = 50)
    private String authorUsername;

    @Column(nullable = false, length = 16)
    private String authorRole;

    @Column(columnDefinition = "TEXT", nullable = false)
    private String body;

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

    public Article getArticle() { return article; }
    public void setArticle(Article article) { this.article = article; }

    public ArticleComment getParentComment() { return parentComment; }
    public void setParentComment(ArticleComment parentComment) { this.parentComment = parentComment; }

    public List<ArticleComment> getReplies() { return replies; }
    public void setReplies(List<ArticleComment> replies) { this.replies = replies; }

    public String getReplyToUsername() { return replyToUsername; }
    public void setReplyToUsername(String replyToUsername) { this.replyToUsername = replyToUsername; }

    public ReaderUser getReaderUser() { return readerUser; }
    public void setReaderUser(ReaderUser readerUser) { this.readerUser = readerUser; }

    public String getAuthorUsername() { return authorUsername; }
    public void setAuthorUsername(String authorUsername) { this.authorUsername = authorUsername; }

    public String getAuthorRole() { return authorRole; }
    public void setAuthorRole(String authorRole) { this.authorRole = authorRole; }

    public String getBody() { return body; }
    public void setBody(String body) { this.body = body; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
