package com.nexora.backend.config;

import com.nexora.backend.entity.InteractionType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * Ensures the PostgreSQL CHECK constraint on user_article_interaction.event_type
 * includes all InteractionType enum values (Hibernate ddl-auto=update does not
 * alter existing CHECK constraints when new enum constants are added).
 */
@Component
public class UserInteractionConstraintInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(UserInteractionConstraintInitializer.class);

    private final JdbcTemplate jdbcTemplate;
    private final DataSource dataSource;

    public UserInteractionConstraintInitializer(JdbcTemplate jdbcTemplate, DataSource dataSource) {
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
            log.warn("Skipping interaction constraint check: unable to inspect database metadata ({})", e.getMessage());
            return;
        }

        String allowedValues = Arrays.stream(InteractionType.values())
                .map(type -> "'" + type.name() + "'")
                .collect(Collectors.joining(", "));

        jdbcTemplate.execute(
                "ALTER TABLE user_article_interaction DROP CONSTRAINT IF EXISTS user_article_interaction_event_type_check"
        );
        jdbcTemplate.execute(
                "ALTER TABLE user_article_interaction ADD CONSTRAINT user_article_interaction_event_type_check " +
                        "CHECK (event_type IN (" + allowedValues + "))"
        );
        log.info("Verified PostgreSQL CHECK constraint on user_article_interaction.event_type.");
    }
}
