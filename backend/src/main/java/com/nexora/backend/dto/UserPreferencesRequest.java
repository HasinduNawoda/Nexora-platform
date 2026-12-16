package com.nexora.backend.dto;

import com.nexora.backend.entity.MediaFormat;
import com.nexora.backend.entity.ReadingDepth;
import com.nexora.backend.entity.TechnicalLevel;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.ArrayList;
import java.util.List;

public class UserPreferencesRequest {

    @Size(max = 50, message = "Too many preferred categories")
    private List<Long> categoryIds = new ArrayList<>();

    @NotNull(message = "Preferred reading depth is required")
    private ReadingDepth preferredDepth = ReadingDepth.ANY;

    @NotNull(message = "Preferred technical level is required")
    private TechnicalLevel preferredTechLevel = TechnicalLevel.ANY;

    @NotNull(message = "Preferred media format is required")
    private MediaFormat preferredMediaFormat = MediaFormat.BALANCED;

    private boolean onboardingCompleted = true;

    public List<Long> getCategoryIds() { return categoryIds; }
    public void setCategoryIds(List<Long> categoryIds) { this.categoryIds = categoryIds != null ? categoryIds : new ArrayList<>(); }

    public ReadingDepth getPreferredDepth() { return preferredDepth; }
    public void setPreferredDepth(ReadingDepth preferredDepth) { this.preferredDepth = preferredDepth; }

    public TechnicalLevel getPreferredTechLevel() { return preferredTechLevel; }
    public void setPreferredTechLevel(TechnicalLevel preferredTechLevel) { this.preferredTechLevel = preferredTechLevel; }

    public MediaFormat getPreferredMediaFormat() { return preferredMediaFormat; }
    public void setPreferredMediaFormat(MediaFormat preferredMediaFormat) { this.preferredMediaFormat = preferredMediaFormat; }

    public boolean isOnboardingCompleted() { return onboardingCompleted; }
    public void setOnboardingCompleted(boolean onboardingCompleted) { this.onboardingCompleted = onboardingCompleted; }
}
