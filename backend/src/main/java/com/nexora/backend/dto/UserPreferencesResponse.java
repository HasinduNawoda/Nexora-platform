package com.nexora.backend.dto;

import com.nexora.backend.entity.MediaFormat;
import com.nexora.backend.entity.ReadingDepth;
import com.nexora.backend.entity.TechnicalLevel;

import java.util.List;

public record UserPreferencesResponse(
        List<Long> categoryIds,
        List<String> categoryNames,
        ReadingDepth preferredDepth,
        TechnicalLevel preferredTechLevel,
        MediaFormat preferredMediaFormat,
        boolean onboardingCompleted,
        String updatedAt
) {
}
