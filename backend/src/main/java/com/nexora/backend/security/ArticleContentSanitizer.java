package com.nexora.backend.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Sanitizes article content and excerpts on the server before persistence,
 * neutralizing dangerous HTML/script payloads and enforcing safe URL schemes
 * across both block-JSON and legacy plain-text/markdown formats.
 */
@Component
public class ArticleContentSanitizer {

    private static final Pattern DANGEROUS_TAGS = Pattern.compile(
            "(?i)<\\s*(/?\\s*(?:script|iframe|object|embed|svg|style|form|meta|link|base|math)\\b)"
    );
    private static final Pattern EVENT_HANDLER_ATTR = Pattern.compile(
            "(?i)\\bon[a-z]{1,20}\\s*="
    );
    private static final Pattern DANGEROUS_URI_SCHEME = Pattern.compile(
            "(?i)(?:javascript|vbscript|data\\s*:\\s*text/html)\\s*:"
    );

    private final ObjectMapper objectMapper;

    public ArticleContentSanitizer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public String sanitizeContent(String rawContent) {
        if (rawContent == null) {
            return null;
        }
        String trimmed = rawContent.trim();
        if (trimmed.startsWith("[")) {
            try {
                JsonNode root = objectMapper.readTree(trimmed);
                if (root.isArray()) {
                    ArrayNode sanitizedArray = objectMapper.createArrayNode();
                    for (JsonNode item : root) {
                        if (!item.isObject()) {
                            continue;
                        }
                        ObjectNode block = ((ObjectNode) item).deepCopy();
                        sanitizeTextField(block, "text");
                        sanitizeTextField(block, "caption");

                        String type = block.path("type").asText("").toLowerCase(Locale.ROOT);
                        if ("image".equals(type) || "audio".equals(type) || "video".equals(type)) {
                            if (block.has("url") && block.get("url").isTextual()) {
                                String cleanUrl = sanitizeMediaUrl(block.get("url").asText());
                                block.put("url", cleanUrl);
                            }
                        }
                        sanitizedArray.add(block);
                    }
                    return objectMapper.writeValueAsString(sanitizedArray);
                }
            } catch (ResponseStatusException e) {
                throw e;
            } catch (Exception ignored) {
                // Fall through to plain-text sanitization if not valid block JSON.
            }
        }
        return sanitizeText(rawContent);
    }

    public String sanitizePlainText(String raw) {
        if (raw == null) {
            return null;
        }
        return sanitizeText(raw);
    }

    private void sanitizeTextField(ObjectNode block, String fieldName) {
        if (block.has(fieldName) && block.get(fieldName).isTextual()) {
            block.put(fieldName, sanitizeText(block.get(fieldName).asText()));
        }
    }

    private String sanitizeText(String input) {
        if (input == null || input.isEmpty()) {
            return input;
        }
        String noTags = DANGEROUS_TAGS.matcher(input).replaceAll("&lt;$1");
        String noEvents = EVENT_HANDLER_ATTR.matcher(noTags).replaceAll("data-blocked-event=");
        return DANGEROUS_URI_SCHEME.matcher(noEvents).replaceAll("blocked:");
    }

    private String sanitizeMediaUrl(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("/") && !trimmed.startsWith("//")) {
            return trimmed;
        }
        if (trimmed.toLowerCase(Locale.ROOT).startsWith("https://")) {
            return trimmed;
        }
        throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Media URLs must be relative paths or https:// URLs"
        );
    }
}
