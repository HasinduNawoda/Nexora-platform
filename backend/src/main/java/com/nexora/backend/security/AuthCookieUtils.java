package com.nexora.backend.security;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * Manages HttpOnly JWT session cookies alongside Bearer-header fallback and
 * double-submit CSRF cookie/header enforcement for cookie-authenticated state-changing requests.
 */
public final class AuthCookieUtils {

    public static final String SESSION_COOKIE_NAME = "nexora_session";
    public static final String CSRF_COOKIE_NAME = "nexora_csrf";
    public static final String CSRF_HEADER_NAME = "X-Nexora-CSRF";

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final long ADMIN_COOKIE_MAX_AGE_SECONDS = 8L * 60L * 60L;
    private static final long USER_COOKIE_MAX_AGE_SECONDS = 24L * 60L * 60L;

    private AuthCookieUtils() {
    }

    public static String extractCookieToken(HttpServletRequest request) {
        return extractCookieValue(request, SESSION_COOKIE_NAME);
    }

    public static String extractCsrfCookie(HttpServletRequest request) {
        return extractCookieValue(request, CSRF_COOKIE_NAME);
    }

    private static String extractCookieValue(HttpServletRequest request, String name) {
        if (request == null || request.getCookies() == null) {
            return null;
        }
        for (Cookie cookie : request.getCookies()) {
            if (name.equals(cookie.getName())) {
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
        boolean secure = isSecureRequest(request, forceSecure);
        ResponseCookie cookie = ResponseCookie.from(SESSION_COOKIE_NAME, token)
                .httpOnly(true)
                .secure(secure)
                .path("/")
                .sameSite("Lax")
                .maxAge(maxAge)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());

        byte[] csrfBytes = new byte[24];
        SECURE_RANDOM.nextBytes(csrfBytes);
        String csrfToken = Base64.getUrlEncoder().withoutPadding().encodeToString(csrfBytes);
        ResponseCookie csrfCookie = ResponseCookie.from(CSRF_COOKIE_NAME, csrfToken)
                .httpOnly(false)
                .secure(secure)
                .path("/")
                .sameSite("Lax")
                .maxAge(maxAge)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, csrfCookie.toString());
    }

    public static void clearSessionCookie(
            HttpServletRequest request,
            HttpServletResponse response,
            boolean forceSecure) {
        if (response == null) {
            return;
        }
        boolean secure = isSecureRequest(request, forceSecure);
        ResponseCookie cookie = ResponseCookie.from(SESSION_COOKIE_NAME, "")
                .httpOnly(true)
                .secure(secure)
                .path("/")
                .sameSite("Lax")
                .maxAge(0)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());

        ResponseCookie csrfCookie = ResponseCookie.from(CSRF_COOKIE_NAME, "")
                .httpOnly(false)
                .secure(secure)
                .path("/")
                .sameSite("Lax")
                .maxAge(0)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, csrfCookie.toString());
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
