package com.nexora.backend.security;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

/**
 * Manages HttpOnly JWT session cookies alongside Bearer-header fallback and
 * CSRF header enforcement for cookie-authenticated state-changing requests.
 */
public final class AuthCookieUtils {

    public static final String SESSION_COOKIE_NAME = "nexora_session";
    public static final String CSRF_HEADER_NAME = "X-Nexora-CSRF";

    private static final long ADMIN_COOKIE_MAX_AGE_SECONDS = 8L * 60L * 60L;
    private static final long USER_COOKIE_MAX_AGE_SECONDS = 24L * 60L * 60L;

    private AuthCookieUtils() {
    }

    public static String extractCookieToken(HttpServletRequest request) {
        if (request == null || request.getCookies() == null) {
            return null;
        }
        for (Cookie cookie : request.getCookies()) {
            if (SESSION_COOKIE_NAME.equals(cookie.getName())) {
                String value = cookie.getValue();
                if (value != null && !value.isBlank()) {
                    return value.trim();
                }
            }
        }
        return null;
    }

    public static String extractBearerOrCookieToken(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String authHeader = request.getHeader("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7).trim();
            if (!token.isEmpty()) {
                return token;
            }
        }
        return extractCookieToken(request);
    }

    public static void addSessionCookie(
            HttpServletRequest request,
            HttpServletResponse response,
            String token,
            String role,
            boolean forceSecure) {
        if (response == null || token == null || token.isBlank()) {
            return;
        }
        long maxAge = SecurityRoles.ADMIN.equals(role)
                ? ADMIN_COOKIE_MAX_AGE_SECONDS
                : USER_COOKIE_MAX_AGE_SECONDS;
        ResponseCookie cookie = ResponseCookie.from(SESSION_COOKIE_NAME, token)
                .httpOnly(true)
                .secure(isSecureRequest(request, forceSecure))
                .path("/")
                .sameSite("Lax")
                .maxAge(maxAge)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    public static void clearSessionCookie(
            HttpServletRequest request,
            HttpServletResponse response,
            boolean forceSecure) {
        if (response == null) {
            return;
        }
        ResponseCookie cookie = ResponseCookie.from(SESSION_COOKIE_NAME, "")
                .httpOnly(true)
                .secure(isSecureRequest(request, forceSecure))
                .path("/")
                .sameSite("Lax")
                .maxAge(0)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private static boolean isSecureRequest(HttpServletRequest request, boolean forceSecure) {
        if (forceSecure) {
            return true;
        }
        if (request == null) {
            return false;
        }
        if (request.isSecure()) {
            return true;
        }
        String forwardedProto = request.getHeader("X-Forwarded-Proto");
        return "https".equalsIgnoreCase(forwardedProto);
    }
}
