package com.nexora.backend.dto;

import com.nexora.backend.entity.ReadingFontSize;
import jakarta.validation.constraints.NotNull;

public class UpdateFeedSettingsRequest {

    @NotNull(message = "emaWidgetEnabled is required")
    private Boolean emaWidgetEnabled;

    @NotNull(message = "highlightAskEnabled is required")
    private Boolean highlightAskEnabled;

    @NotNull(message = "readingFontSize is required")
    private ReadingFontSize readingFontSize;

    public Boolean getEmaWidgetEnabled() { return emaWidgetEnabled; }
    public void setEmaWidgetEnabled(Boolean emaWidgetEnabled) { this.emaWidgetEnabled = emaWidgetEnabled; }

    public Boolean getHighlightAskEnabled() { return highlightAskEnabled; }
    public void setHighlightAskEnabled(Boolean highlightAskEnabled) { this.highlightAskEnabled = highlightAskEnabled; }

    public ReadingFontSize getReadingFontSize() { return readingFontSize; }
    public void setReadingFontSize(ReadingFontSize readingFontSize) { this.readingFontSize = readingFontSize; }
}
