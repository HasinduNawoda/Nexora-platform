package com.nexora.backend.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;

/**
 * Ensures PostgreSQL pgvector extension, article_ml_profile table, and HNSW
 * cosine-distance index exist on startup.
 */
@Component
@Order(10)
public class ArticleVectorIndexInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ArticleVectorIndexInitializer.class);

    private final JdbcTemplate jdbcTemplate;
    private final DataSource dataSource;

    public ArticleVectorIndexInitializer(JdbcTemplate jdbcTemplate, DataSource dataSource) {
        this.jdbcTemplate = jdbcTemplate;
        this.dataSource = dataSource;
    }

    @Override
    public void run(ApplicationArguments args) {
        try (Connection conn = dataSource.getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            if (product == null || !product.toLowerCase().contains("postgresql")) {
                return;
            }
        } catch (Exception e) {
            log.warn("Skipping pgvector setup: unable to inspect database metadata ({})", e.getMessage());
            return;
        }

        try {
            jdbcTemplate.execute("CREATE EXTENSION IF NOT EXISTS vector");
        } catch (Exception e) {
            log.warn("Could not run CREATE EXTENSION vector ({}); checking if vector type already exists.", e.getMessage());
        }

        Integer vectorCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM pg_type WHERE typname = 'vector'",
                Integer.class
        );
        if (vectorCount == null || vectorCount == 0) {
            log.warn("PostgreSQL 'vector' type is not available; skipping article_ml_profile setup.");
            return;
        }

        jdbcTemplate.execute(
                "CREATE TABLE IF NOT EXISTS article_ml_profile (" +
                        "article_id BIGINT PRIMARY KEY REFERENCES article(id) ON DELETE CASCADE, " +
                        "embedding vector(384) NOT NULL, " +
                        "reading_depth VARCHAR(24) NOT NULL, " +
                        "technical_level VARCHAR(24) NOT NULL, " +
                        "media_format VARCHAR(24) NOT NULL, " +
                        "word_count INT NOT NULL, " +
                        "estimated_read_minutes INT NOT NULL, " +
                        "content_hash VARCHAR(64) NOT NULL, " +
                        "model_name VARCHAR(128) NOT NULL, " +
                        "indexed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()" +
                        ")"
        );

        jdbcTemplate.execute(
                "CREATE INDEX IF NOT EXISTS idx_article_ml_embedding_hnsw " +
                        "ON article_ml_profile USING hnsw (embedding vector_cosine_ops)"
        );
        log.info("Verified PostgreSQL pgvector article_ml_profile table and HNSW index.");
    }
}
