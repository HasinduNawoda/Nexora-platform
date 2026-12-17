package com.nexora.backend.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "user_preference")
public class UserPreference {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private ReaderUser user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private ReadingDepth preferredDepth = ReadingDepth.ANY;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private TechnicalLevel preferredTechLevel = TechnicalLevel.ANY;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private MediaFormat preferredMediaFormat = MediaFormat.BALANCED;

    @Column(nullable = false)
    private boolean onboardingCompleted = false;

    @Column
    private Boolean emaWidgetEnabled = Boolean.TRUE;

    @Column
    private Boolean highlightAskEnabled = Boolean.TRUE;

    @Enumerated(EnumType.STRING)
    @Column(length = 16)
    private ReadingFontSize readingFontSize = ReadingFontSize.STANDARD;

    @Column(nullable = false)
    private Instant updatedAt;

    @ManyToMany
    @JoinTable(
            name = "user_preferred_categories",
            joinColumns = @JoinColumn(name = "preference_id"),
            inverseJoinColumns = @JoinColumn(name = "category_id")
    )
    private List<Category> preferredCategories = new ArrayList<>();

    @PrePersist
    @PreUpdate
    protected void touch() {
        updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public ReaderUser getUser() { return user; }
    public void setUser(ReaderUser user) { this.user = user; }

    public ReadingDepth getPreferredDepth() { return preferredDepth; }
    public void setPreferredDepth(ReadingDepth preferredDepth) { this.preferredDepth = preferredDepth; }

    public TechnicalLevel getPreferredTechLevel() { return preferredTechLevel; }
    public void setPreferredTechLevel(TechnicalLevel preferredTechLevel) { this.preferredTechLevel = preferredTechLevel; }

    public MediaFormat getPreferredMediaFormat() { return preferredMediaFormat; }
    public void setPreferredMediaFormat(MediaFormat preferredMediaFormat) { this.preferredMediaFormat = preferredMediaFormat; }

    public boolean isOnboardingCompleted() { return onboardingCompleted; }
    public void setOnboardingCompleted(boolean onboardingCompleted) { this.onboardingCompleted = onboardingCompleted; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }

    public List<Category> getPreferredCategories() { return preferredCategories; }
    public void setPreferredCategories(List<Category> preferredCategories) { this.preferredCategories = preferredCategories; }

    public boolean isEmaWidgetEnabled() { return emaWidgetEnabled == null || emaWidgetEnabled; }
    public void setEmaWidgetEnabled(Boolean emaWidgetEnabled) { this.emaWidgetEnabled = emaWidgetEnabled; }

    public boolean isHighlightAskEnabled() { return highlightAskEnabled == null || highlightAskEnabled; }
    public void setHighlightAskEnabled(Boolean highlightAskEnabled) { this.highlightAskEnabled = highlightAskEnabled; }

    public ReadingFontSize getReadingFontSize() {
        return readingFontSize != null ? readingFontSize : ReadingFontSize.STANDARD;
    }
    public void setReadingFontSize(ReadingFontSize readingFontSize) { this.readingFontSize = readingFontSize; }
}
