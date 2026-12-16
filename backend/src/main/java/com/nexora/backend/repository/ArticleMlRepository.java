package com.nexora.backend.repository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Native pgvector access layer for article_ml_profile without coupling JPA entities
 * to PostgreSQL vector types.
 */
@Repository
public class ArticleMlRepository {

    private static final Logger log = LoggerFactory.getLogger(ArticleMlRepository.class);

    public record ArticleMlProfileRow(
            long articleId,
            float[] embedding,
            String readingDepth,
            String technicalLevel,
            String mediaFormat,
            int wordCount,
            int estimatedReadMinutes,
            String contentHash
    ) {
    }

    private final JdbcTemplate jdbcTemplate;

    public ArticleMlRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public boolean isVectorTableAvailable() {
        try {
            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.tables WHERE table_name = 'article_ml_profile'",
                    Integer.class
            );
            return count != null && count > 0;
        } catch (Exception e) {
            return false;
        }
    }

    public Optional<String> findContentHash(long articleId) {
        try {
            List<String> rows = jdbcTemplate.query(
                    "SELECT content_hash FROM article_ml_profile WHERE article_id = ?",
                    (rs, rowNum) -> rs.getString("content_hash"),
                    articleId
            );
            return rows.isEmpty() ? Optional.empty() : Optional.ofNullable(rows.get(0));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    public void upsertProfile(
            long articleId,
            float[] embedding,
            String readingDepth,
            String technicalLevel,
            String mediaFormat,
            int wordCount,
            int estimatedReadMinutes,
            String contentHash,
            String modelName) {
        String vectorLiteral = toVectorLiteral(embedding);
        jdbcTemplate.update(
                "INSERT INTO article_ml_profile " +
                        "(article_id, embedding, reading_depth, technical_level, media_format, word_count, estimated_read_minutes, content_hash, model_name, indexed_at) " +
                        "VALUES (?, CAST(? AS vector), ?, ?, ?, ?, ?, ?, ?, NOW()) " +
                        "ON CONFLICT (article_id) DO UPDATE SET " +
                        "embedding = EXCLUDED.embedding, " +
                        "reading_depth = EXCLUDED.reading_depth, " +
                        "technical_level = EXCLUDED.technical_level, " +
                        "media_format = EXCLUDED.media_format, " +
                        "word_count = EXCLUDED.word_count, " +
                        "estimated_read_minutes = EXCLUDED.estimated_read_minutes, " +
                        "content_hash = EXCLUDED.content_hash, " +
                        "model_name = EXCLUDED.model_name, " +
                        "indexed_at = NOW()",
                articleId,
                vectorLiteral,
                readingDepth,
                technicalLevel,
                mediaFormat,
                wordCount,
                estimatedReadMinutes,
                contentHash,
                modelName
        );
    }

    public Map<Long, ArticleMlProfileRow> findProfilesByArticleIds(Collection<Long> articleIds) {
        if (articleIds == null || articleIds.isEmpty() || !isVectorTableAvailable()) {
            return Collections.emptyMap();
        }
        String placeholders = String.join(",", Collections.nCopies(articleIds.size(), "?"));
        String sql = "SELECT article_id, embedding::text AS emb_text, reading_depth, technical_level, " +
                "media_format, word_count, estimated_read_minutes, content_hash " +
                "FROM article_ml_profile WHERE article_id IN (" + placeholders + ")";

        Map<Long, ArticleMlProfileRow> map = new LinkedHashMap<>();
        jdbcTemplate.query(sql, rs -> {
            long id = rs.getLong("article_id");
            float[] emb = parseVectorLiteral(rs.getString("emb_text"));
            map.put(id, new ArticleMlProfileRow(
                    id,
                    emb,
                    rs.getString("reading_depth"),
                    rs.getString("technical_level"),
                    rs.getString("media_format"),
                    rs.getInt("word_count"),
                    rs.getInt("estimated_read_minutes"),
                    rs.getString("content_hash")
            ));
        }, articleIds.toArray());
        return map;
    }

    public List<Long> findTopSimilarPublishedArticleIds(
            float[] userVector,
            Set<Long> excludeIds,
            int limit) {
        if (userVector == null || userVector.length == 0 || limit <= 0 || !isVectorTableAvailable()) {
            return List.of();
        }
        String vecLiteral = toVectorLiteral(userVector);
        try {
            if (excludeIds == null || excludeIds.isEmpty()) {
                return jdbcTemplate.query(
                        "SELECT p.article_id FROM article_ml_profile p " +
                                "JOIN article a ON a.id = p.article_id " +
                                "WHERE a.status = 'PUBLISHED' " +
                                "ORDER BY p.embedding <=> CAST(? AS vector) ASC " +
                                "LIMIT ?",
                        (rs, rowNum) -> rs.getLong("article_id"),
                        vecLiteral,
                        limit
                );
            }
            String placeholders = String.join(",", Collections.nCopies(excludeIds.size(), "?"));
            Object[] params = new Object[excludeIds.size() + 2];
            int idx = 0;
            for (Long exId : excludeIds) {
                params[idx++] = exId;
            }
            params[idx++] = vecLiteral;
            params[idx] = limit;

            return jdbcTemplate.query(
                    "SELECT p.article_id FROM article_ml_profile p " +
                            "JOIN article a ON a.id = p.article_id " +
                            "WHERE a.status = 'PUBLISHED' AND p.article_id NOT IN (" + placeholders + ") " +
                            "ORDER BY p.embedding <=> CAST(? AS vector) ASC " +
                            "LIMIT ?",
                    (rs, rowNum) -> rs.getLong("article_id"),
                    params
            );
        } catch (Exception e) {
            log.warn("pgvector similarity retrieval failed: {}", e.getMessage());
            return List.of();
        }
    }

    public static String toVectorLiteral(float[] embedding) {
        if (embedding == null || embedding.length == 0) {
            return "[]";
        }
        StringBuilder sb = new StringBuilder(embedding.length * 8);
        sb.append('[');
        for (int i = 0; i < embedding.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(embedding[i]);
        }
        sb.append(']');
        return sb.toString();
    }

    public static float[] parseVectorLiteral(String literal) {
        if (literal == null || literal.length() < 2) {
            return new float[0];
        }
        String trimmed = literal.trim();
        if (trimmed.startsWith("[")) trimmed = trimmed.substring(1);
        if (trimmed.endsWith("]")) trimmed = trimmed.substring(0, trimmed.length() - 1);
        if (trimmed.isBlank()) {
            return new float[0];
        }
        String[] parts = trimmed.split(",");
        float[] vec = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            vec[i] = Float.parseFloat(parts[i].trim());
        }
        return vec;
    }
}
