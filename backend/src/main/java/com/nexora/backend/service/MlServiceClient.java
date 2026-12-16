package com.nexora.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.nexora.backend.entity.Article;
import com.nexora.backend.entity.Category;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class MlServiceClient {

    private static final Logger log = LoggerFactory.getLogger(MlServiceClient.class);

    public record EmbedArticleResult(
            long articleId,
            float[] embedding,
            int wordCount,
            int estimatedReadMinutes,
            String readingDepth,
            String technicalLevel,
            String mediaFormat,
            String modelName
    ) {
    }

    public record InteractionSignalPayload(
            long articleId,
            String eventType,
            float[] embedding,
            String createdAt
    ) {
    }

    public record CandidatePayload(
            long articleId,
            List<String> categories,
            String readingDepth,
            String technicalLevel,
            String mediaFormat,
            String date,
            long views,
            float[] embedding
    ) {
    }

    public record RankedItemResult(
            long articleId,
            double score,
            List<String> reasons,
            Map<String, Double> featureBreakdown
    ) {
    }

    public record MlRecommendResult(
            List<RankedItemResult> items,
            float[] userVector,
            String modelVersion
    ) {
    }

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final boolean enabled;
    private final String baseUrl;
    private final String internalToken;

    @Autowired
    public MlServiceClient(
            ObjectMapper objectMapper,
            @Value("${ml.service.enabled:true}") boolean enabled,
            @Value("${ml.service.url:http://localhost:8000}") String baseUrl,
            @Value("${ml.service.internal-token:}") String internalToken) {
        this(
                objectMapper,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build(),
                enabled,
                baseUrl,
                internalToken
        );
    }

    MlServiceClient(
            ObjectMapper objectMapper,
            HttpClient httpClient,
            boolean enabled,
            String baseUrl,
            String internalToken) {
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
        this.enabled = enabled;
        String trimmed = baseUrl != null ? baseUrl.trim() : "http://localhost:8000";
        this.baseUrl = trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
        this.internalToken = internalToken != null ? internalToken.trim() : "";
    }

    public boolean isEnabled() {
        return enabled;
    }

    public Optional<EmbedArticleResult> embedArticle(Article article) {
        if (!enabled || article == null || article.getId() == null) {
            return Optional.empty();
        }
        try {
            ObjectNode root = objectMapper.createObjectNode();
            root.put("article_id", article.getId());
            root.put("title", article.getTitle() != null ? article.getTitle() : "Untitled");
            if (article.getExcerpt() != null) {
                root.put("excerpt", article.getExcerpt());
            }
            root.put("content", article.getContent() != null ? article.getContent() : "");
            if (article.getReadTime() != null) {
                root.put("read_time", article.getReadTime());
            }
            ArrayNode cats = root.putArray("categories");
            if (article.getCategories() != null) {
                for (Category c : article.getCategories()) {
                    if (c != null && c.getName() != null) {
                        cats.add(c.getName());
                    }
                }
            }

            JsonNode resp = postJson("/internal/embed-article", objectMapper.writeValueAsString(root), Duration.ofSeconds(10));
            if (resp == null) {
                return Optional.empty();
            }

            float[] vec = parseVector(resp.path("embedding"));
            if (vec.length == 0) {
                return Optional.empty();
            }

            return Optional.of(new EmbedArticleResult(
                    resp.path("article_id").asLong(article.getId()),
                    vec,
                    resp.path("word_count").asInt(0),
                    resp.path("estimated_read_minutes").asInt(3),
                    resp.path("reading_depth").asText("STANDARD"),
                    resp.path("technical_level").asText("PRACTITIONER"),
                    resp.path("media_format").asText("BALANCED"),
                    resp.path("model_name").asText("unknown")
            ));
        } catch (Exception e) {
            log.warn("ML embedArticle failed for article {}: {}", article.getId(), e.getMessage());
            return Optional.empty();
        }
    }

    public Optional<float[]> embedQuery(String text) {
        if (!enabled || text == null || text.isBlank()) {
            return Optional.empty();
        }
        try {
            ObjectNode root = objectMapper.createObjectNode();
            root.put("text", text);
            JsonNode resp = postJson("/internal/embed-query", objectMapper.writeValueAsString(root), Duration.ofSeconds(5));
            if (resp == null) {
                return Optional.empty();
            }
            float[] vec = parseVector(resp.path("embedding"));
            return vec.length > 0 ? Optional.of(vec) : Optional.empty();
        } catch (Exception e) {
            log.warn("ML embedQuery failed: {}", e.getMessage());
            return Optional.empty();
        }
    }

    public Optional<MlRecommendResult> recommend(
            List<String> preferredCategories,
            String preferredDepth,
            String preferredTechLevel,
            String preferredMediaFormat,
            List<InteractionSignalPayload> interactions,
            float[] precomputedUserVector,
            List<CandidatePayload> candidates,
            int limit) {
        if (!enabled || candidates == null || candidates.isEmpty()) {
            return Optional.empty();
        }
        try {
            ObjectNode root = objectMapper.createObjectNode();

            ObjectNode profileNode = root.putObject("user_profile");
            ArrayNode prefCatsNode = profileNode.putArray("preferred_categories");
            for (String cat : preferredCategories) {
                prefCatsNode.add(cat);
            }
            profileNode.put("preferred_depth", preferredDepth);
            profileNode.put("preferred_tech_level", preferredTechLevel);
            profileNode.put("preferred_media_format", preferredMediaFormat);

            ArrayNode interactionsNode = root.putArray("interactions");
            if (interactions != null) {
                for (InteractionSignalPayload sig : interactions) {
                    ObjectNode node = interactionsNode.addObject();
                    node.put("article_id", sig.articleId());
                    node.put("event_type", sig.eventType());
                    if (sig.createdAt() != null) {
                        node.put("created_at", sig.createdAt());
                    }
                    if (sig.embedding() != null && sig.embedding().length > 0) {
                        putFloatArray(node.putArray("embedding"), sig.embedding());
                    }
                }
            }

            if (precomputedUserVector != null && precomputedUserVector.length > 0) {
                putFloatArray(root.putArray("user_vector"), precomputedUserVector);
            }

            ArrayNode candArray = root.putArray("candidates");
            for (CandidatePayload cand : candidates) {
                ObjectNode node = candArray.addObject();
                node.put("article_id", cand.articleId());
                ArrayNode cats = node.putArray("categories");
                for (String c : cand.categories()) {
                    cats.add(c);
                }
                node.put("reading_depth", cand.readingDepth());
                node.put("technical_level", cand.technicalLevel());
                node.put("media_format", cand.mediaFormat());
                if (cand.date() != null) {
                    node.put("date", cand.date());
                }
                node.put("views", cand.views());
                if (cand.embedding() != null && cand.embedding().length > 0) {
                    putFloatArray(node.putArray("embedding"), cand.embedding());
                }
            }

            root.put("limit", limit);

            JsonNode resp = postJson("/internal/recommend", objectMapper.writeValueAsString(root), Duration.ofSeconds(8));
            if (resp == null) {
                return Optional.empty();
            }

            List<RankedItemResult> items = new ArrayList<>();
            for (JsonNode itemNode : resp.path("items")) {
                List<String> reasons = new ArrayList<>();
                for (JsonNode r : itemNode.path("reasons")) {
                    reasons.add(r.asText());
                }
                Map<String, Double> breakdown = new LinkedHashMap<>();
                JsonNode bd = itemNode.path("feature_breakdown");
                if (bd.isObject()) {
                    bd.fields().forEachRemaining(e -> breakdown.put(e.getKey(), e.getValue().asDouble()));
                }
                items.add(new RankedItemResult(
                        itemNode.path("article_id").asLong(),
                        itemNode.path("score").asDouble(),
                        reasons,
                        breakdown
                ));
            }

            float[] userVec = parseVector(resp.path("user_vector"));
            String modelVersion = resp.path("model_version").asText("hybrid-mmr-v1");

            return Optional.of(new MlRecommendResult(items, userVec.length > 0 ? userVec : null, modelVersion));
        } catch (Exception e) {
            log.warn("ML recommend call failed: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private JsonNode postJson(String path, String body, Duration timeout) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(timeout)
                .header("Content-Type", "application/json");
        if (!internalToken.isEmpty()) {
            builder.header("X-Internal-Token", internalToken);
        }
        HttpRequest req = builder
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            log.warn("ML service {} returned status {}", path, response.statusCode());
            return null;
        }
        return objectMapper.readTree(response.body());
    }

    private static float[] parseVector(JsonNode arrayNode) {
        if (arrayNode == null || !arrayNode.isArray() || arrayNode.isEmpty()) {
            return new float[0];
        }
        float[] vec = new float[arrayNode.size()];
        for (int i = 0; i < arrayNode.size(); i++) {
            vec[i] = (float) arrayNode.get(i).asDouble();
        }
        return vec;
    }

    private static void putFloatArray(ArrayNode target, float[] values) {
        for (float v : values) {
            target.add(v);
        }
    }
}
