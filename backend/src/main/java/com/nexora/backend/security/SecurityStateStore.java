package com.nexora.backend.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Lightweight PostgreSQL-backed persistence for security rate-limit counters,
 * IP quarantines, login lockouts, and view-count cooldowns so enforcement
 * survives server restarts. Falls back gracefully when JdbcTemplate is unavailable
 * (e.g., isolated unit tests).
 */
@Component
public class SecurityStateStore {

    private static final Logger log = LoggerFactory.getLogger(SecurityStateStore.class);
    private static final int PURGE_EVERY_N_WRITES = 50;

    private final JdbcTemplate jdbcTemplate;
    private final AtomicInteger writeCounter = new AtomicInteger(0);
    private volatile boolean initialized = false;
    private volatile boolean unavailable = false;

    public SecurityStateStore(ObjectProvider<JdbcTemplate> jdbcTemplateProvider) {
        this.jdbcTemplate = jdbcTemplateProvider != null ? jdbcTemplateProvider.getIfAvailable() : null;
    }

    private boolean ensureTable() {
        if (jdbcTemplate == null || unavailable) {
            return false;
        }
        if (initialized) {
            return true;
        }
        synchronized (this) {
            if (initialized) {
                return true;
            }
            if (unavailable) {
                return false;
            }
            try {
                jdbcTemplate.execute(
                        "CREATE TABLE IF NOT EXISTS security_kv_state ("
                                + "state_key VARCHAR(255) PRIMARY KEY, "
                                + "num_val BIGINT NOT NULL, "
                                + "expires_at_ms BIGINT NOT NULL)"
                );
                initialized = true;
                return true;
            } catch (Exception e) {
                unavailable = true;
                log.debug("SecurityStateStore DB persistence unavailable, using in-memory fallback: {}", e.getMessage());
                return false;
            }
        }
    }

    public Long getExpiryIfActive(String key, long nowMs) {
        if (!ensureTable()) {
            return null;
        }
        try {
            List<Long> rows = jdbcTemplate.query(
                    "SELECT expires_at_ms FROM security_kv_state WHERE state_key = ?",
                    (rs, rowNum) -> rs.getLong("expires_at_ms"),
                    key
            );
            if (rows.isEmpty()) {
                return null;
            }
            long expiresAt = rows.get(0);
            if (nowMs >= expiresAt) {
                deleteKey(key);
                return null;
            }
            return expiresAt;
        } catch (Exception e) {
            return null;
        }
    }

    public void putExpiry(String key, long expiresAtMs) {
        if (!ensureTable()) {
            return;
        }
        try {
            int updated = jdbcTemplate.update(
                    "UPDATE security_kv_state SET num_val = 1, expires_at_ms = ? WHERE state_key = ?",
                    expiresAtMs, key
            );
            if (updated == 0) {
                jdbcTemplate.update(
                        "INSERT INTO security_kv_state (state_key, num_val, expires_at_ms) VALUES (?, 1, ?)",
                        key, expiresAtMs
                );
            }
            maybePurgeExpired(System.currentTimeMillis());
        } catch (Exception ignored) {
        }
    }

    public void deleteKey(String key) {
        if (!ensureTable()) {
            return;
        }
        try {
            jdbcTemplate.update("DELETE FROM security_kv_state WHERE state_key = ?", key);
        } catch (Exception ignored) {
        }
    }

    /**
     * Increments a fixed-window counter in the database and returns true if within maxAllowed.
     * Returns null if DB persistence is unavailable so callers can fall back to in-memory tracking.
     */
    public Boolean tryIncrementWindow(String key, long windowMs, int maxAllowed, long nowMs) {
        if (!ensureTable()) {
            return null;
        }
        try {
            List<long[]> rows = jdbcTemplate.query(
                    "SELECT num_val, expires_at_ms FROM security_kv_state WHERE state_key = ?",
                    (rs, rowNum) -> new long[]{rs.getLong("num_val"), rs.getLong("expires_at_ms")},
                    key
            );
            if (rows.isEmpty() || nowMs >= rows.get(0)[1]) {
                long newExpiry = nowMs + windowMs;
                if (rows.isEmpty()) {
                    jdbcTemplate.update(
                            "INSERT INTO security_kv_state (state_key, num_val, expires_at_ms) VALUES (?, 1, ?)",
                            key, newExpiry
                    );
                } else {
                    jdbcTemplate.update(
                            "UPDATE security_kv_state SET num_val = 1, expires_at_ms = ? WHERE state_key = ?",
                            newExpiry, key
                    );
                }
                maybePurgeExpired(nowMs);
                return true;
            }
            long currentCount = rows.get(0)[0];
            if (currentCount >= maxAllowed) {
                return false;
            }
            jdbcTemplate.update(
                    "UPDATE security_kv_state SET num_val = num_val + 1 WHERE state_key = ?",
                    key
            );
            maybePurgeExpired(nowMs);
            return true;
        } catch (Exception e) {
            return null;
        }
    }

    private void maybePurgeExpired(long nowMs) {
        if (writeCounter.incrementAndGet() % PURGE_EVERY_N_WRITES == 0) {
            purgeExpired(nowMs);
        }
    }

    public void purgeExpired(long nowMs) {
        if (!ensureTable()) {
            return;
        }
        try {
            jdbcTemplate.update("DELETE FROM security_kv_state WHERE expires_at_ms <= ?", nowMs);
        } catch (Exception ignored) {
        }
    }
}
