package com.nexora.backend.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;

/**
 * Widens legacy varchar(255) columns on news_item to TEXT in PostgreSQL,
 * since Hibernate ddl-auto=update does not alter existing column types.
 */
@Component
public class NewsItemSchemaInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(NewsItemSchemaInitializer.class);

    private final JdbcTemplate jdbcTemplate;
    private final DataSource dataSource;

    public NewsItemSchemaInitializer(JdbcTemplate jdbcTemplate, DataSource dataSource) {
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
            log.warn("Skipping news_item column check: unable to inspect database metadata ({})", e.getMessage());
            return;
        }

        String regclass = jdbcTemplate.queryForObject("SELECT to_regclass('news_item')::text", String.class);
        if (regclass == null) {
            log.debug("Skipping news_item column check: table news_item does not exist yet.");
            return;
        }

        jdbcTemplate.execute(
                "ALTER TABLE news_item " +
                        "ALTER COLUMN title TYPE TEXT, " +
                        "ALTER COLUMN source TYPE TEXT, " +
                        "ALTER COLUMN source_url TYPE TEXT"
        );
        log.info("Verified PostgreSQL TEXT columns on news_item (title, source, source_url).");
    }
}
