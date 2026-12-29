package com.nexora.backend.dto;

import jakarta.validation.constraints.Size;
import java.util.List;

public class NewsletterDigestRequest {

    @Size(max = 20, message = "Up to 20 articles can be included in one digest")
    private List<Long> articleIds;

    @Size(max = 1000, message = "Short summary must be 1000 characters or fewer")
    private String leadSummary;

    @Size(max = 220, message = "Subject must be 220 characters or fewer")
    private String subject;

    public List<Long> getArticleIds() { return articleIds; }
    public void setArticleIds(List<Long> articleIds) { this.articleIds = articleIds; }

    public String getLeadSummary() { return leadSummary; }
    public void setLeadSummary(String leadSummary) { this.leadSummary = leadSummary; }

    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }
}
