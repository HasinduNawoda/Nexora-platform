package com.nexora.backend.config;

import com.nexora.backend.security.ClientIpUtils;
import com.nexora.backend.security.JwtFilter;
import com.nexora.backend.security.OriginVerifyFilter;
import com.nexora.backend.service.LoginSecurityService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.lang.NonNull;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtFilter jwtFilter;
    private final String originVerifySecret;
    private final boolean originVerifyRequired;
    private final boolean trustProxyHeaders;
    private final ObjectProvider<LoginSecurityService> loginSecurityServiceProvider;

    public SecurityConfig(
            JwtFilter jwtFilter,
            String originVerifySecret) {
        this(jwtFilter, originVerifySecret, false, false, null);
    }

    public SecurityConfig(
            JwtFilter jwtFilter,
            String originVerifySecret,
            boolean originVerifyRequired) {
        this(jwtFilter, originVerifySecret, originVerifyRequired, false, null);
    }

    @Autowired
    public SecurityConfig(
            JwtFilter jwtFilter,
            @Value("${security.origin-verify-secret:}") String originVerifySecret,
            @Value("${security.origin-verify-required:false}") boolean originVerifyRequired,
            @Value("${chat.trust-proxy-headers:false}") boolean trustProxyHeaders,
            ObjectProvider<LoginSecurityService> loginSecurityServiceProvider) {
        this.jwtFilter = jwtFilter;
        this.originVerifySecret = originVerifySecret;
        this.originVerifyRequired = originVerifyRequired;
        this.trustProxyHeaders = trustProxyHeaders;
        this.loginSecurityServiceProvider = loginSecurityServiceProvider;
    }

    private OncePerRequestFilter honeypotQuarantineFilter() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(
                    @NonNull HttpServletRequest request,
                    @NonNull HttpServletResponse response,
                    @NonNull FilterChain filterChain) throws ServletException, IOException {
                LoginSecurityService securityService = loginSecurityServiceProvider != null
                        ? loginSecurityServiceProvider.getIfAvailable()
                        : null;
                String path = request.getRequestURI();
                if (securityService != null && shouldEnforceQuarantine(path)) {
                    String clientIp = ClientIpUtils.resolve(request, trustProxyHeaders);
                    if (securityService.isQuarantined(clientIp)) {
                        writeAuthError(response, 429, "Access temporarily blocked due to suspicious activity.");
                        return;
                    }
                }
                filterChain.doFilter(request, response);
            }
        };
    }

    private boolean shouldEnforceQuarantine(String path) {
        if (path == null) {
            return false;
        }
        return "/api/chat".equals(path)
                || path.startsWith("/api/newsletter/")
                || "/api/articles".equals(path)
                || path.startsWith("/api/articles/")
                || "/api/categories".equals(path)
                || path.startsWith("/api/categories/")
                || path.startsWith("/api/auth/")
                || path.startsWith("/api/user/")
                || path.startsWith("/api/recommendations");
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    private void writeAuthError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"" + message + "\"}");
    }

    @Bean
    public AuthenticationEntryPoint authenticationEntryPoint() {
        return (request, response, authException) -> writeAuthError(response, 401, "Unauthorized");
    }

    @Bean
    public AccessDeniedHandler accessDeniedHandler() {
        return (request, response, accessDeniedException) -> writeAuthError(response, 403, "Forbidden");
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .cors(cors -> {})
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(headers -> headers
                        .contentTypeOptions(Customizer.withDefaults())
                        .frameOptions(frame -> frame.deny())
                        .referrerPolicy(referrer -> referrer
                                .policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                )
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(authenticationEntryPoint())
                        .accessDeniedHandler(accessDeniedHandler())
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/error").permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/logout").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/user/login").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/chat").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/newsletter/subscribe", "/api/newsletter/unsubscribe").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/articles/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/categories/**").permitAll()
                        // Decoy honeypot endpoints that trap automated scanners before quarantine
                        .requestMatchers(
                                "/wp-login.php",
                                "/wp-admin",
                                "/wp-admin/**",
                                "/.env",
                                "/.git/config",
                                "/xmlrpc.php",
                                "/phpmyadmin",
                                "/phpmyadmin/**",
                                "/api/login",
                                "/api/v1/auth/login",
                                "/api/users/login",
                                "/api/admin/config",
                                "/actuator/env",
                                "/actuator/heapdump"
                        ).permitAll()
                        // Readers & admins can post or delete comments (ownership checked in CommentService)
                        .requestMatchers(HttpMethod.POST, "/api/articles/*/comments").hasAnyRole("USER", "ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/articles/*/comments/*").hasAnyRole("USER", "ADMIN")
                        // Strict RBAC separation: readers (ROLE_USER) can never access CMS/admin routes
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/articles/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/articles/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/articles/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/categories/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/categories/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/categories/**").hasRole("ADMIN")
                        .requestMatchers("/api/user/**", "/api/recommendations/**").hasRole("USER")
                        .anyRequest().authenticated()
                )
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(honeypotQuarantineFilter(), JwtFilter.class)
                .addFilterBefore(new OriginVerifyFilter(originVerifySecret, originVerifyRequired), JwtFilter.class);

        return http.build();
    }
}
