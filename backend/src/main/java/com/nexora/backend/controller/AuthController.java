package com.nexora.backend.controller;

import com.nexora.backend.dto.LoginRequest;
import com.nexora.backend.dto.LoginResponse;
import com.nexora.backend.dto.RegisterRequest;
import com.nexora.backend.entity.ReaderUser;
import com.nexora.backend.entity.UserPreference;
import com.nexora.backend.repository.AdminRepository;
import com.nexora.backend.repository.ReaderUserRepository;
import com.nexora.backend.repository.UserPreferenceRepository;
import com.nexora.backend.security.AuthCookieUtils;
import com.nexora.backend.security.ClientIpUtils;
import com.nexora.backend.security.JwtUtil;
import com.nexora.backend.security.SecurityRoles;
import com.nexora.backend.security.TokenRevocationService;
import com.nexora.backend.service.LoginSecurityService;
import com.nexora.backend.service.NewsletterService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    // Valid BCrypt hash used only when username is not found, eliminating username-enumeration timing leaks.
    private static final String DUMMY_BCRYPT_HASH =
            "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";
    private static final java.util.Set<String> RESERVED_USERNAMES = java.util.Set.of(
            "admin", "administrator", "root", "system", "support", "nexora"
    );

    private final AdminRepository adminRepository;
    private final ReaderUserRepository readerUserRepository;
    private final UserPreferenceRepository userPreferenceRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final TokenRevocationService tokenRevocationService;
    private final LoginSecurityService loginSecurityService;
    private final boolean trustProxyHeaders;
    private final boolean forceSecureCookie;

    @Autowired(required = false)
    private NewsletterService newsletterService;

    public AuthController(
            AdminRepository adminRepository,
            ReaderUserRepository readerUserRepository,
            UserPreferenceRepository userPreferenceRepository,
            PasswordEncoder passwordEncoder,
            JwtUtil jwtUtil,
            TokenRevocationService tokenRevocationService,
            LoginSecurityService loginSecurityService,
            @Value("${chat.trust-proxy-headers:false}") boolean trustProxyHeaders,
            @Value("${security.cookie-secure:false}") boolean forceSecureCookie) {
        this.adminRepository = adminRepository;
        this.readerUserRepository = readerUserRepository;
        this.userPreferenceRepository = userPreferenceRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.tokenRevocationService = tokenRevocationService;
        this.loginSecurityService = loginSecurityService;
        this.trustProxyHeaders = trustProxyHeaders;
        this.forceSecureCookie = forceSecureCookie;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        String clientIp = ClientIpUtils.resolve(httpRequest, trustProxyHeaders);
        String username = request.getUsername().trim();

        loginSecurityService.checkLoginAllowed(clientIp, username);

        // Form-field honeypot: bots populating the hidden field get a generic 401 and an IP quarantine.
        if (request.getWebsite() != null && !request.getWebsite().isBlank()) {
            loginSecurityService.recordHoneypotTrigger(
                    clientIp,
                    "FORM_FIELD_TRAP",
                    "/api/auth/login",
                    httpRequest.getHeader("User-Agent"),
                    username
            );
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Invalid username or password"));
        }

        var adminOpt = adminRepository.findByUsername(username);
        String targetHash = adminOpt.map(a -> a.getPasswordHash()).orElse(DUMMY_BCRYPT_HASH);
        boolean passwordMatches = passwordEncoder.matches(request.getPassword(), targetHash);

        if (adminOpt.isPresent() && passwordMatches) {
            loginSecurityService.recordSuccessfulLogin(clientIp, username);
            int tv = adminOpt.get().getTokenVersion();
            String token = tv == 0
                    ? jwtUtil.generateToken(adminOpt.get().getUsername(), SecurityRoles.ADMIN)
                    : jwtUtil.generateToken(adminOpt.get().getUsername(), SecurityRoles.ADMIN, tv);
            AuthCookieUtils.addSessionCookie(httpRequest, httpResponse, token, SecurityRoles.ADMIN, forceSecureCookie);
            if (isBrowserCookieFlow(httpRequest)) {
                return ResponseEntity.ok(Map.of("authenticated", true));
            }
            return ResponseEntity.ok(new LoginResponse(token));
        }

        loginSecurityService.recordFailedAttempt(clientIp, username);
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("error", "Invalid username or password"));
    }

    @PostMapping("/register")
    @Transactional
    public ResponseEntity<?> register(
            @Valid @RequestBody RegisterRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        String clientIp = ClientIpUtils.resolve(httpRequest, trustProxyHeaders);
        String username = request.getUsername().trim();
        String normalized = username.toLowerCase(Locale.ROOT);

        loginSecurityService.checkRegistrationAllowed(clientIp, normalized);

        if (request.getWebsite() != null && !request.getWebsite().isBlank()) {
            loginSecurityService.recordHoneypotTrigger(
                    clientIp,
                    "FORM_FIELD_TRAP",
                    "/api/auth/register",
                    httpRequest.getHeader("User-Agent"),
                    username
            );
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("error", "Registration failed"));
        }

        if (RESERVED_USERNAMES.contains(normalized)
                || adminRepository.findByUsernameIgnoreCase(normalized).isPresent()
                || readerUserRepository.existsByUsernameNormalized(normalized)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("error", "Unable to create account with the provided username or email."));
        }

        if (request.isNewsletterOptIn()
                && (request.getEmail() == null || request.getEmail().trim().isEmpty())) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("error", "Email address is required to receive news updates."));
        }

        ReaderUser user = new ReaderUser();
        user.setUsername(username);
        user.setUsernameNormalized(normalized);
        if (request.getEmail() != null && !request.getEmail().trim().isEmpty()) {
            String normalizedEmail = request.getEmail().trim().toLowerCase(Locale.ROOT);
            if (readerUserRepository.findByEmailIgnoreCase(normalizedEmail).isPresent()) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(Map.of("error", "Unable to create account with the provided username or email."));
            }
            user.setEmail(normalizedEmail);
        }
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setLastLoginAt(Instant.now());

        try {
            ReaderUser saved = readerUserRepository.save(user);
            UserPreference pref = new UserPreference();
            pref.setUser(saved);
            userPreferenceRepository.save(pref);
            if (newsletterService != null) {
                newsletterService.syncSubscriberOnRegistration(saved, request.isNewsletterOptIn());
            }

            String token = saved.getTokenVersion() == 0
                    ? jwtUtil.generateToken(saved.getUsername(), SecurityRoles.USER)
                    : jwtUtil.generateToken(saved.getUsername(), SecurityRoles.USER, saved.getTokenVersion());
            AuthCookieUtils.addSessionCookie(httpRequest, httpResponse, token, SecurityRoles.USER, forceSecureCookie);
            if (isBrowserCookieFlow(httpRequest)) {
                return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("authenticated", true));
            }
            return ResponseEntity.status(HttpStatus.CREATED).body(new LoginResponse(token));
        } catch (DataIntegrityViolationException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("error", "Unable to create account with the provided username or email."));
        }
    }

    @PostMapping("/user/login")
    @Transactional
    public ResponseEntity<?> userLogin(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        String clientIp = ClientIpUtils.resolve(httpRequest, trustProxyHeaders);
        String username = request.getUsername().trim();
        String normalized = username.toLowerCase(Locale.ROOT);

        loginSecurityService.checkLoginAllowed(clientIp, normalized);

        if (request.getWebsite() != null && !request.getWebsite().isBlank()) {
            loginSecurityService.recordHoneypotTrigger(
                    clientIp,
                    "FORM_FIELD_TRAP",
                    "/api/auth/user/login",
                    httpRequest.getHeader("User-Agent"),
                    username
            );
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Invalid username or password"));
        }

        var userOpt = readerUserRepository.findByUsernameNormalized(normalized);
        String targetHash = userOpt.map(ReaderUser::getPasswordHash).orElse(DUMMY_BCRYPT_HASH);
        boolean passwordMatches = passwordEncoder.matches(request.getPassword(), targetHash);

        if (userOpt.isPresent() && passwordMatches) {
            ReaderUser user = userOpt.get();
            loginSecurityService.recordSuccessfulLogin(clientIp, normalized);
            user.setLastLoginAt(Instant.now());
            readerUserRepository.save(user);
            int tv = user.getTokenVersion();
            String token = tv == 0
                    ? jwtUtil.generateToken(user.getUsername(), SecurityRoles.USER)
                    : jwtUtil.generateToken(user.getUsername(), SecurityRoles.USER, tv);
            AuthCookieUtils.addSessionCookie(httpRequest, httpResponse, token, SecurityRoles.USER, forceSecureCookie);
            if (isBrowserCookieFlow(httpRequest)) {
                return ResponseEntity.ok(Map.of("authenticated", true));
            }
            return ResponseEntity.ok(new LoginResponse(token));
        }

        loginSecurityService.recordFailedAttempt(clientIp, normalized);
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("error", "Invalid username or password"));
    }

    @PostMapping("/logout")
    @Transactional
    public ResponseEntity<Void> logout(HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        String token = AuthCookieUtils.extractBearerOrCookieToken(httpRequest);
        if (token != null && !token.isBlank()) {
            long expMs = 0L;
            try {
                expMs = jwtUtil.extractExpirationMillis(token);
            } catch (Exception ignored) {
                // Still revoke with default TTL if expiration cannot be parsed
            }
            tokenRevocationService.revoke(token, expMs);
            try {
                String username = jwtUtil.extractUsername(token);
                String role = jwtUtil.extractRole(token);
                if (username != null && !username.isBlank()) {
                    if (SecurityRoles.USER.equals(role)) {
                        readerUserRepository.findByUsernameNormalized(username.trim().toLowerCase(Locale.ROOT))
                                .ifPresent(user -> {
                                    user.setTokenVersion(user.getTokenVersion() + 1);
                                    readerUserRepository.save(user);
                                });
                    } else if (SecurityRoles.ADMIN.equals(role)) {
                        adminRepository.findByUsername(username.trim())
                                .ifPresent(admin -> {
                                    admin.setTokenVersion(admin.getTokenVersion() + 1);
                                    adminRepository.save(admin);
                                });
                    }
                }
            } catch (Exception ignored) {
                // Token may be malformed or already expired; in-memory revocation still applies
            }
        }
        AuthCookieUtils.clearSessionCookie(httpRequest, httpResponse, forceSecureCookie);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public ResponseEntity<Map<String, Object>> me(Authentication authentication) {
        if (authentication == null || authentication.getName() == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Unauthorized"));
        }
        String role = authentication.getAuthorities().stream()
                .map(a -> a.getAuthority())
                .filter(auth -> auth.startsWith("ROLE_"))
                .map(auth -> auth.substring(5))
                .findFirst()
                .orElse(SecurityRoles.USER);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("username", authentication.getName());
        body.put("role", role);

        if (SecurityRoles.USER.equals(role)) {
            readerUserRepository.findByUsernameNormalized(authentication.getName().trim().toLowerCase(Locale.ROOT))
                    .ifPresent(reader -> {
                        body.put("email", reader.getEmail());
                        body.put("avatarUrl", reader.getAvatarUrl());
                        if (newsletterService != null) {
                            body.put("newsletterSubscribed", newsletterService.isReaderSubscribed(reader));
                        }
                    });
        }
        return ResponseEntity.ok(body);
    }

    private boolean isBrowserCookieFlow(HttpServletRequest request) {
        String csrf = request.getHeader(AuthCookieUtils.CSRF_HEADER_NAME);
        return csrf != null && !csrf.isBlank();
    }
}
