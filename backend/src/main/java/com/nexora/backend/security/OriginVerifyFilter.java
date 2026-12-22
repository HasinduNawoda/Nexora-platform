package com.nexora.backend.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.lang.NonNull;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * When {@code security.origin-verify-secret} is configured, rejects direct requests
 * that bypass the edge proxy (e.g., Cloudflare Worker) without a constant-time
 * matching {@code X-Origin-Verify} header. Local health checks remain accessible.
 */
public class OriginVerifyFilter extends OncePerRequestFilter {

    public static final String ORIGIN_VERIFY_HEADER = "X-Origin-Verify";

    private final byte[] expectedSecretBytes;
    private final boolean requireSecret;

    public OriginVerifyFilter(String expectedSecret) {
        this(expectedSecret, false);
    }

    public OriginVerifyFilter(String expectedSecret, boolean requireSecret) {
        String trimmed = expectedSecret != null ? expectedSecret.trim() : "";
        this.expectedSecretBytes = trimmed.isEmpty()
                ? null
                : trimmed.getBytes(StandardCharsets.UTF_8);
        this.requireSecret = requireSecret;
    }

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain) throws ServletException, IOException {

        String path = request.getRequestURI();
        if ("/actuator/health".equals(path) || (path != null && path.startsWith("/actuator/health/"))) {
            filterChain.doFilter(request, response);
            return;
        }

        if (expectedSecretBytes == null) {
            if (requireSecret) {
                reject(response);
                return;
            }
            filterChain.doFilter(request, response);
            return;
        }

        String provided = request.getHeader(ORIGIN_VERIFY_HEADER);
        if (provided == null || provided.isBlank()) {
            reject(response);
            return;
        }

        byte[] providedBytes = provided.trim().getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expectedSecretBytes, providedBytes)) {
            reject(response);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private void reject(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"Forbidden\"}");
    }
}
