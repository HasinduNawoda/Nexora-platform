package com.nexora.backend.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
public class Article {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank(message = "Title is required")
    @Size(max = 200, message = "Title must be under 200 characters")
    private String title;

    @NotBlank(message = "Slug is required")
    @Size(max = 200, message = "Slug must be under 200 characters")
    @Pattern(
            regexp = "^[a-z0-9]+(?:-[a-z0-9]+)*$",
            message = "Slug must contain only lowercase letters, numbers, and hyphens"
    )
    @Column(unique = true)
    private String slug;

    @Size(max = 1000, message = "Excerpt must be under 1000 characters")
    private String excerpt;

    @Column(columnDefinition = "TEXT")
    @NotBlank(message = "Content is required")
    @Size(max = 5000000, message = "Content exceeds maximum length")
    private String content;

    @Size(max = 120, message = "Author must be under 120 characters")
    private String author;

    private LocalDate date;

    private String readTime;

    private Long views = 0L;

    private Long commentCount = 0L;

    private boolean featured = false;

    @Enumerated(EnumType.STRING)
    private ArticleStatus status;

    @Size(max = 1000, message = "Image path must be under 1000 characters")
    private String imagePath;

    @Size(max = 200, message = "Meta title must be under 200 characters")
    private String metaTitle;

    @Size(max = 500, message = "Meta description must be under 500 characters")
    private String metaDescription;

    @ManyToMany
    @JoinTable(
            name = "article_categories",
            joinColumns = @JoinColumn(name = "article_id"),
            inverseJoinColumns = @JoinColumn(name = "category_id")
    )
    private List<Category> categories = new ArrayList<>();

    // Keep all your existing getters and setters exactly as they are — don't delete them
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getSlug() { return slug; }
    public void setSlug(String slug) { this.slug = slug; }
    public String getExcerpt() { return excerpt; }
    public void setExcerpt(String excerpt) { this.excerpt = excerpt; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getAuthor() { return author; }
    public void setAuthor(String author) { this.author = author; }
    public LocalDate getDate() { return date; }
    public void setDate(LocalDate date) { this.date = date; }
    public String getReadTime() { return readTime; }
    public void setReadTime(String readTime) { this.readTime = readTime; }
    public Long getViews() { return views; }
    public void setViews(Long views) { this.views = views; }
    public Long getCommentCount() { return commentCount != null ? commentCount : 0L; }
    public void setCommentCount(Long commentCount) { this.commentCount = commentCount; }
    public boolean isFeatured() { return featured; }
    public void setFeatured(boolean featured) { this.featured = featured; }
    public ArticleStatus getStatus() { return status; }
    public void setStatus(ArticleStatus status) { this.status = status; }
    public String getImagePath() { return imagePath; }
    public void setImagePath(String imagePath) { this.imagePath = imagePath; }
    public String getMetaTitle() { return metaTitle; }
    public void setMetaTitle(String metaTitle) { this.metaTitle = metaTitle; }
    public String getMetaDescription() { return metaDescription; }
    public void setMetaDescription(String metaDescription) { this.metaDescription = metaDescription; }
    public List<Category> getCategories() { return categories; }
    public void setCategories(List<Category> categories) { this.categories = categories; }
}