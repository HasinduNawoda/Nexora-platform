package com.nexora.backend.controller;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.Map;

/**
 * Lightweight liveness/readiness probe for Docker, load balancers, and CI.
 * Intentionally avoids exposing sensitive internals like /actuator/env or /actuator/heapdump,
 * which remain trapped by {@link HoneypotController}.
 */
@RestController
public class HealthController {

    private final DataSource dataSource;

    public HealthController(ObjectProvider<DataSource> dataSourceProvider) {
        this.dataSource = dataSourceProvider.getIfAvailable();
    }

    @GetMapping("/actuator/health")
    public ResponseEntity<Map<String, String>> health() {
        if (dataSource != null) {
            try (Connection conn = dataSource.getConnection()) {
                if (!conn.isValid(2)) {
                    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                            .body(Map.of("status", "DOWN"));
                }
            } catch (Exception e) {
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                        .body(Map.of("status", "DOWN"));
            }
        }
        return ResponseEntity.ok(Map.of("status", "UP"));
    }
}
