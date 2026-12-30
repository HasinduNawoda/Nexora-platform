package com.nexora.backend.service;

import com.nexora.backend.entity.Article;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.net.URI;
import java.time.Year;
import java.util.List;
import java.util.Locale;

/**
 * Builds clean, responsive, XSS-safe HTML and plain-text email digests
 * matching the Nexora editorial aesthetic for Gmail delivery.
 */
@Component
public class NewsletterEmailBuilder {

    private final String siteBaseUrl;

    public NewsletterEmailBuilder(
            @Value("${newsletter.site-base-url:https://nexora.hasindunawoda78.workers.dev}") String siteBaseUrl) {
        String trimmed = siteBaseUrl != null ? siteBaseUrl.trim() : "https://nexora.hasindunawoda78.workers.dev";
        this.siteBaseUrl = trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    public record RenderedEmail(String subject, String htmlBody, String plainTextBody, String unsubscribeUrl) {
        public RenderedEmail(String subject, String htmlBody, String plainTextBody) {
            this(subject, htmlBody, plainTextBody, null);
        }
    }

    public RenderedEmail build(
            String subject,
            List<Article> orderedArticles,
            String leadSummary,
            String unsubscribeToken) {
        String safeSubject = (subject != null && !subject.isBlank()) ? subject.trim() : "Nexora Daily Update";
        String unsubUrl = (unsubscribeToken != null && !unsubscribeToken.isBlank())
                ? siteBaseUrl + "/unsubscribe?token=" + unsubscribeToken
                : siteBaseUrl + "/unsubscribe";

        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"UTF-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1.0\">")
                .append("<title>").append(esc(safeSubject)).append("</title></head>")
                .append("<body style=\"margin:0;padding:0;background-color:#F7F8FA;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Inter,Arial,sans-serif;color:#0B0F1A;\">")
                .append("<table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\" style=\"background-color:#F7F8FA;padding:28px 12px;\">")
                .append("<tr><td align=\"center\">")
                .append("<table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\" style=\"max-width:600px;background-color:#FFFFFF;border-radius:16px;overflow:hidden;border:1px solid #E2E8F0;box-shadow:0 8px 30px rgba(11,15,26,0.06);\">")
                // Signature Nexora top bar
                .append("<tr><td style=\"height:4px;background:linear-gradient(90deg,#00A8FF 0%,#3D5AFE 52%,#7C3AED 100%);font-size:0;line-height:0;\">&nbsp;</td></tr>")
                // Header
                .append("<tr><td style=\"padding:28px 28px 16px 28px;\">")
                .append("<div style=\"font-size:12px;font-weight:700;letter-spacing:0.14em;text-transform:uppercase;color:#3D5AFE;\">NEXORA</div>")
                .append("<h1 style=\"margin:8px 0 6px 0;font-size:24px;line-height:1.25;font-weight:700;color:#0B0F1A;\">")
                .append(esc(safeSubject))
                .append("</h1>")
                .append("<p style=\"margin:0;font-size:14px;line-height:1.5;color:#64748B;\">AI &amp; Technology, dispatched daily</p>")
                .append("</td></tr>");

        StringBuilder text = new StringBuilder();
        text.append(safeSubject).append("\n")
                .append("AI & Technology, dispatched daily\n")
                .append("========================================\n\n");

        for (int i = 0; i < orderedArticles.size(); i++) {
            Article article = orderedArticles.get(i);
            boolean isLead = (i == 0);
            String title = article.getTitle() != null ? article.getTitle().trim() : "Untitled";
            String excerpt = article.getExcerpt() != null ? article.getExcerpt().trim() : "";
            String articleUrl = siteBaseUrl + "/articles/" + (article.getSlug() != null ? article.getSlug().trim() : article.getId());
            String thumbUrl = resolveAbsoluteImageUrl(article.getImagePath());
            String customLeadNote = (isLead && leadSummary != null && !leadSummary.isBlank()) ? leadSummary.trim() : null;

            html.append("<tr><td style=\"padding:12px 28px 20px 28px;\">");
            if (thumbUrl != null) {
                html.append("<a href=\"").append(esc(articleUrl)).append("\" target=\"_blank\" rel=\"noopener noreferrer\" style=\"display:block;text-decoration:none;margin-bottom:14px;\">")
                        .append("<img src=\"").append(esc(thumbUrl)).append("\" alt=\"").append(esc(title))
                        .append("\" style=\"display:block;width:100%;max-height:280px;object-fit:cover;border-radius:12px;border:1px solid #E2E8F0;\">")
                        .append("</a>");
            }
            html.append("<h2 style=\"margin:0 0 8px 0;font-size:19px;line-height:1.35;font-weight:700;color:#0B0F1A;\">")
                    .append(esc(title))
                    .append("</h2>");

            if (!excerpt.isEmpty()) {
                html.append("<p style=\"margin:0 0 10px 0;font-size:14.5px;line-height:1.6;color:#334155;\">")
                        .append(esc(excerpt))
                        .append("</p>");
            }

            // Special short summary block directly under the #1 (lead/best) article
            if (isLead && customLeadNote != null && !customLeadNote.equals(excerpt)) {
                html.append("<div style=\"margin:10px 0 12px 0;padding:12px 14px;border-left:3px solid #3D5AFE;background-color:#F8FAFC;border-radius:0 8px 8px 0;font-size:13.5px;line-height:1.55;color:#1E293B;\">")
                        .append("<strong style=\"color:#3D5AFE;font-size:11px;text-transform:uppercase;letter-spacing:0.06em;display:block;margin-bottom:4px;\">Editor's Quick Summary</strong>")
                        .append(esc(customLeadNote))
                        .append("</div>");
            }

            html.append("<a href=\"").append(esc(articleUrl)).append("\" target=\"_blank\" rel=\"noopener noreferrer\" ")
                    .append("style=\"display:inline-block;font-size:13.5px;font-weight:600;color:#3D5AFE;text-decoration:underline;\">")
                    .append("Read the article &rarr;")
                    .append("</a>");

            if (i < orderedArticles.size() - 1) {
                html.append("<div style=\"margin-top:20px;border-bottom:1px solid #E2E8F0;\"></div>");
            }
            html.append("</td></tr>");

            text.append(i + 1).append(". ").append(title).append("\n");
            if (!excerpt.isEmpty()) {
                text.append(excerpt).append("\n");
            }
            if (isLead && customLeadNote != null && !customLeadNote.equals(excerpt)) {
                text.append("Quick Summary: ").append(customLeadNote).append("\n");
            }
            text.append("Read: ").append(articleUrl).append("\n\n");
        }

        // Footer
        html.append("<tr><td style=\"padding:20px 28px 28px 28px;border-top:1px solid #E2E8F0;background-color:#F8FAFC;text-align:center;\">")
                .append("<p style=\"margin:0 0 6px 0;font-size:12px;color:#64748B;\">&copy; ").append(Year.now().getValue()).append(" Nexora. All rights reserved.</p>")
                .append("<p style=\"margin:0;font-size:12px;color:#64748B;\">No longer want these updates? ")
                .append("<a href=\"").append(esc(unsubUrl)).append("\" target=\"_blank\" rel=\"noopener noreferrer\" style=\"color:#3D5AFE;text-decoration:underline;\">Unsubscribe</a>")
                .append("</p>")
                .append("</td></tr>")
                .append("</table></td></tr></table></body></html>");

        text.append("----------------------------------------\n")
                .append("Unsubscribe: ").append(unsubUrl).append("\n");

        return new RenderedEmail(safeSubject, html.toString(), text.toString(), unsubUrl);
    }

    private String resolveAbsoluteImageUrl(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("/") && !trimmed.startsWith("//")) {
            return siteBaseUrl + trimmed;
        }
        try {
            URI uri = URI.create(trimmed);
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && !uri.getHost().isBlank()) {
                return trimmed;
            }
        } catch (IllegalArgumentException ignored) {
        }
        return null;
    }

    private String esc(String raw) {
        return HtmlUtils.htmlEscape(raw != null ? raw : "");
    }
}
