package com.nexora.backend.security;

import com.nexora.backend.entity.Admin;
import com.nexora.backend.entity.ReaderUser;
import com.nexora.backend.repository.AdminRepository;
import com.nexora.backend.repository.ReaderUserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Component
public class JwtFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;
    private final TokenRevocationService tokenRevocationService;
    private final ObjectProvider<ReaderUserRepository> readerUserRepositoryProvider;
    private final ObjectProvider<AdminRepository> adminRepositoryProvider;

    public JwtFilter(
            JwtUtil jwtUtil,
            TokenRevocationService tokenRevocationService,
            ObjectProvider<ReaderUserRepository> readerUserRepositoryProvider,
            ObjectProvider<AdminRepository> adminRepositoryProvider) {
        this.jwtUtil = jwtUtil;
        this.tokenRevocationService = tokenRevocationService;
        this.readerUserRepositoryProvider = readerUserRepositoryProvider;
        this.adminRepositoryProvider = adminRepositoryProvider;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {

        String authHeader = request.getHeader("Authorization");
        String token = null;
        boolean usedCookieAuth = false;

        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            token = authHeader.substring(7).trim();
        } else {
            token = AuthCookieUtils.extractCookieToken(request);
            usedCookieAuth = token != null;
        }

        if (token != null && !token.isBlank()) {
            if (usedCookieAuth && isUnsafeMethod(request.getMethod())) {
                String csrfHeader = request.getHeader(AuthCookieUtils.CSRF_HEADER_NAME);
                String csrfCookie = AuthCookieUtils.extractCsrfCookie(request);
                boolean missingHeader = csrfHeader == null || csrfHeader.isBlank();
                boolean cookieMismatch = csrfCookie != null && !MessageDigest.isEqual(
                        csrfCookie.getBytes(StandardCharsets.UTF_8),
                        (csrfHeader != null ? csrfHeader.trim() : "").getBytes(StandardCharsets.UTF_8));
                if (missingHeader || cookieMismatch) {
                    SecurityContextHolder.clearContext();
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    response.setContentType("application/json");
                    response.getWriter().write("{\"error\":\"Missing or invalid CSRF protection header\"}");
                    return;
                }
            }
            try {
                if (!tokenRevocationService.isRevoked(token) && jwtUtil.isTokenValid(token)) {
                    String username = jwtUtil.extractUsername(token);
                    String role = jwtUtil.extractRole(token);

                    if (username != null && !username.isBlank() && SecurityRoles.isValidRole(role)
                            && isTokenVersionActive(username, role, token)) {
                        UsernamePasswordAuthenticationToken authToken =
                                new UsernamePasswordAuthenticationToken(
                                        username,
                                        null,
                                        List.of(new SimpleGrantedAuthority("ROLE_" + role))
                                );

                        SecurityContextHolder.getContext().setAuthentication(authToken);
                    }
                }
            } catch (Exception ignored) {
                SecurityContextHolder.clearContext();
            }
        }

        filterChain.doFilter(request, response);
    }

    private boolean isUnsafeMethod(String method) {
        return "POST".equalsIgnoreCase(method)
                || "PUT".equalsIgnoreCase(method)
                || "PATCH".equalsIgnoreCase(method)
                || "DELETE".equalsIgnoreCase(method);
    }

    private boolean isTokenVersionActive(String username, String role, String token) {
        int tokenVersion = jwtUtil.extractTokenVersion(token);
        if (SecurityRoles.USER.equals(role)) {
            ReaderUserRepository repo = readerUserRepositoryProvider.getIfAvailable();
            if (repo == null) {
                return true;
            }
            Optional<ReaderUser> user = repo.findByUsernameNormalized(username.trim().toLowerCase(Locale.ROOT));
            return user.isPresent() && user.get().getTokenVersion() == tokenVersion;
        }
        if (SecurityRoles.ADMIN.equals(role)) {
            AdminRepository repo = adminRepositoryProvider.getIfAvailable();
            if (repo == null) {
                return true;
            }
            Optional<Admin> admin = repo.findByUsername(username);
            return admin.isPresent() && admin.get().getTokenVersion() == tokenVersion;
        }
        return false;
    }
}
