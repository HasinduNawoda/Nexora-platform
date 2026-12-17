package com.nexora.backend.security;

import jakarta.servlet.http.HttpServletRequest;

import java.util.regex.Pattern;

/**
 * Resolves and validates the caller's IP address consistently across controllers,
 * honoring proxy headers only when explicitly configured as trusted.
 */
public final class ClientIpUtils {

    private static final int MAX_IP_LENGTH = 45;
    private static final Pattern SAFE_IP_LITERAL = Pattern.compile("^[0-9a-fA-F.:]+$");

    private ClientIpUtils() {
    }

    public static String resolve(HttpServletRequest request, boolean trustProxyHeaders) {
        if (request == null) {
            return "unknown";
        }
        if (trustProxyHeaders) {
            String cfIp = sanitizeIpLiteral(request.getHeader("CF-Connecting-IP"));
            if (cfIp != null) {
                return cfIp;
            }
            String realIp = sanitizeIpLiteral(request.getHeader("X-Real-IP"));
            if (realIp != null) {
                return realIp;
            }
            String forwardedFor = request.getHeader("X-Forwarded-For");
            if (forwardedFor != null && !forwardedFor.isBlank()) {
                String[] hops = forwardedFor.split(",");
                // When multiple hops exist without CF-Connecting-IP/X-Real-IP, take the rightmost
                // proxy-appended IP so a client-supplied leftmost spoofed entry is not trusted.
                for (int i = hops.length - 1; i >= 0; i--) {
                    String candidate = sanitizeIpLiteral(hops[i]);
                    if (candidate != null) {
                        return candidate;
                    }
                }
            }
        }
        String remoteAddr = sanitizeIpLiteral(request.getRemoteAddr());
        return remoteAddr != null ? remoteAddr : "unknown";
    }

    static String sanitizeIpLiteral(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_IP_LENGTH) {
            return null;
        }
        if (!SAFE_IP_LITERAL.matcher(trimmed).matches()) {
            return null;
        }
        if (!trimmed.contains(".") && !trimmed.contains(":")) {
            return null;
        }
        return trimmed;
    }
}
