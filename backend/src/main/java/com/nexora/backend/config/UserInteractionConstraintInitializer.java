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
import java.util.List;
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

        String regclass = jdbcTemplate.queryForObject("SELECT to_regclass('user_article_interaction')::text", String.class);
        if (regclass == null) {
            log.debug("Skipping interaction constraint check: table user_article_interaction does not exist yet.");
            return;
        }

        List<String> constraintNames = jdbcTemplate.queryForList(
                "SELECT con.conname FROM pg_constraint con " +
                        "JOIN pg_class rel ON rel.oid = con.conrelid " +
                        "WHERE rel.relname = 'user_article_interaction' " +
                        "AND con.contype = 'c' " +
                        "AND pg_get_constraintdef(con.oid) ILIKE '%event_type%'",
                String.class
        );

        for (String name : constraintNames) {
            if (name == null || name.isBlank()) continue;
            String quoted = "\"" + name.replace("\"", "\"\"") + "\"";
            jdbcTemplate.execute("ALTER TABLE user_article_interaction DROP CONSTRAINT IF EXISTS " + quoted);
        }

        String allowedValues = Arrays.stream(InteractionType.values())
                .map(type -> "'" + type.name() + "'")
                .collect(Collectors.joining(", "));

        jdbcTemplate.execute(
                "ALTER TABLE user_article_interaction ADD CONSTRAINT user_article_interaction_event_type_check " +
                        "CHECK (event_type IN (" + allowedValues + "))"
        );
        log.info("Verified PostgreSQL CHECK constraint on user_article_interaction.event_type (dropped {} old constraint(s)).", constraintNames.size());
    }
}
