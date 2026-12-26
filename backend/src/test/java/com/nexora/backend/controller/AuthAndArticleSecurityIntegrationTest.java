package com.nexora.backend.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexora.backend.config.SecurityConfig;
import com.nexora.backend.entity.Admin;
import com.nexora.backend.entity.Article;
import com.nexora.backend.entity.ArticleStatus;
import com.nexora.backend.entity.ReaderUser;
import com.nexora.backend.exception.GlobalExceptionHandler;
import com.nexora.backend.repository.AdminRepository;
import com.nexora.backend.repository.ArticleRepository;
import com.nexora.backend.repository.CategoryRepository;
import com.nexora.backend.repository.ReaderUserRepository;
import com.nexora.backend.repository.UserPreferenceRepository;
import com.nexora.backend.security.ArticleContentSanitizer;
import com.nexora.backend.security.JwtFilter;
import com.nexora.backend.security.JwtUtil;
import com.nexora.backend.security.SecurityRoles;
import com.nexora.backend.security.TokenRevocationService;
import com.nexora.backend.service.CloudinaryService;
import com.nexora.backend.service.LoginSecurityService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = {AuthController.class, HoneypotController.class, ArticleController.class, UploadController.class, HealthController.class})
@Import({
        SecurityConfig.class,
        JwtFilter.class,
        TokenRevocationService.class,
        GlobalExceptionHandler.class,
        LoginSecurityService.class,
        ArticleContentSanitizer.class
})
@TestPropertySource(properties = {
        "chat.trust-proxy-headers=false"
})
class AuthAndArticleSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private LoginSecurityService loginSecurityService;

    @MockitoBean
    private AdminRepository adminRepository;

    @MockitoBean
    private ReaderUserRepository readerUserRepository;

    @MockitoBean
    private UserPreferenceRepository userPreferenceRepository;

    @MockitoBean
    private ArticleRepository articleRepository;

    @MockitoBean
    private CategoryRepository categoryRepository;

    @MockitoBean
    private JwtUtil jwtUtil;

    @MockitoBean
    private CloudinaryService cloudinaryService;

    private Article publishedArticle;
    private Article draftArticle;

    @BeforeEach
    void setUp() throws Exception {
        Admin admin = new Admin();
        admin.setId(1L);
        admin.setUsername("nexora_admin");
        admin.setPasswordHash(passwordEncoder.encode("StrongSecret#2026"));

        ReaderUser readerAlice = new ReaderUser();
        readerAlice.setId(2L);
        readerAlice.setUsername("reader_alice");
        readerAlice.setUsernameNormalized("reader_alice");
        readerAlice.setPasswordHash("hashed");

        when(adminRepository.findByUsername("nexora_admin")).thenReturn(Optional.of(admin));
        when(adminRepository.findByUsernameIgnoreCase("nexora_admin")).thenReturn(Optional.of(admin));
        when(readerUserRepository.findByUsernameNormalized("reader_alice")).thenReturn(Optional.of(readerAlice));
        when(jwtUtil.generateToken("nexora_admin", SecurityRoles.ADMIN)).thenReturn("mock-jwt-token");
        when(jwtUtil.isTokenValid("valid-admin-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("valid-admin-jwt")).thenReturn("nexora_admin");
        when(jwtUtil.extractRole("valid-admin-jwt")).thenReturn(SecurityRoles.ADMIN);
        when(jwtUtil.isTokenValid("valid-user-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("valid-user-jwt")).thenReturn("reader_alice");
        when(jwtUtil.extractRole("valid-user-jwt")).thenReturn(SecurityRoles.USER);
        when(jwtUtil.isTokenValid("legacy-no-role-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("legacy-no-role-jwt")).thenReturn("legacy_user");
        when(jwtUtil.extractRole("legacy-no-role-jwt")).thenReturn(null);
        when(jwtUtil.isTokenValid("logout-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("logout-jwt")).thenReturn("nexora_admin");
        when(jwtUtil.extractRole("logout-jwt")).thenReturn(SecurityRoles.ADMIN);
        when(jwtUtil.extractExpirationMillis("logout-jwt")).thenReturn(System.currentTimeMillis() + 60_000L);
        when(cloudinaryService.uploadFile(any())).thenReturn("https://res.cloudinary.com/demo/image/upload/test.png");

        publishedArticle = new Article();
        publishedArticle.setId(1L);
        publishedArticle.setSlug("public-ai-post");
        publishedArticle.setTitle("Public AI Post");
        publishedArticle.setContent("Public content");
        publishedArticle.setDate(LocalDate.of(2026, 12, 15));
        publishedArticle.setStatus(ArticleStatus.PUBLISHED);
        publishedArticle.setViews(5L);

        draftArticle = new Article();
        draftArticle.setId(2L);
        draftArticle.setSlug("secret-draft-post");
        draftArticle.setTitle("Secret Draft");
        draftArticle.setContent("Confidential unreleased news");
        draftArticle.setDate(LocalDate.of(2026, 12, 15));
        draftArticle.setStatus(ArticleStatus.DRAFT);
        draftArticle.setViews(0L);

        when(articleRepository.findByStatus(ArticleStatus.PUBLISHED)).thenReturn(List.of(publishedArticle));
        when(articleRepository.findAll()).thenReturn(List.of(publishedArticle, draftArticle));
        when(articleRepository.findBySlugAndStatus("public-ai-post", ArticleStatus.PUBLISHED))
                .thenReturn(Optional.of(publishedArticle));
        when(articleRepository.findBySlugAndStatus("secret-draft-post", ArticleStatus.PUBLISHED))
                .thenReturn(Optional.empty());
        when(articleRepository.findBySlug("secret-draft-post")).thenReturn(Optional.of(draftArticle));
        when(articleRepository.searchByStatusAndQuery(eq(ArticleStatus.PUBLISHED), eq("secret"), any(org.springframework.data.domain.Pageable.class)))
                .thenReturn(List.of());
    }

    @Test
    void formFieldHoneypotQuarantinesBotIpAndBlocksSubsequentAttemptsEvenWithSpoofedHeader() throws Exception {
        String botBody = objectMapper.writeValueAsString(Map.of(
                "username", "nexora_admin",
                "password", "StrongSecret#2026",
                "website", "http://spam-bot.invalid"
        ));

        mockMvc.perform(post("/api/auth/login")
                        .with(req -> { req.setRemoteAddr("198.51.100.77"); return req; })
                        .header("CF-Connecting-IP", "1.1.1.1")
                        .header("User-Agent", "AutoBot/9.0")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(botBody))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Invalid username or password"));

        assertTrue(loginSecurityService.isQuarantined("198.51.100.77"));
        assertFalse(loginSecurityService.isQuarantined("1.1.1.1"));

        String realBody = objectMapper.writeValueAsString(Map.of(
                "username", "nexora_admin",
                "password", "StrongSecret#2026"
        ));

        mockMvc.perform(post("/api/auth/login")
                        .with(req -> { req.setRemoteAddr("198.51.100.77"); return req; })
                        .header("CF-Connecting-IP", "2.2.2.2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(realBody))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error", containsString("blocked")));
    }

    @Test
    void decoyEndpointTrapsVulnerabilityScannerAndQuarantinesIp() throws Exception {
        mockMvc.perform(get("/wp-login.php")
                        .with(req -> { req.setRemoteAddr("198.51.100.88"); return req; })
                        .header("User-Agent", "Nuclei-Scanner"))
                .andExpect(status().isNotFound());

        assertTrue(loginSecurityService.isQuarantined("198.51.100.88"));

        String validBody = objectMapper.writeValueAsString(Map.of(
                "username", "nexora_admin",
                "password", "StrongSecret#2026"
        ));

        mockMvc.perform(post("/api/auth/login")
                        .with(req -> { req.setRemoteAddr("198.51.100.88"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isTooManyRequests());

        // Quarantined IP is also blocked from non-auth API endpoints like /api/articles/search and /api/articles
        mockMvc.perform(get("/api/articles/search").param("query", "public")
                        .with(req -> { req.setRemoteAddr("198.51.100.88"); return req; }))
                .andExpect(status().isTooManyRequests());
        mockMvc.perform(get("/api/articles")
                        .with(req -> { req.setRemoteAddr("198.51.100.88"); return req; }))
                .andExpect(status().isTooManyRequests());
        mockMvc.perform(get("/api/articles/public-ai-post")
                        .with(req -> { req.setRemoteAddr("198.51.100.88"); return req; }))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void failedLoginsTriggerLockoutWhileValidUserFromCleanIpSucceeds() throws Exception {
        String badBody = objectMapper.writeValueAsString(Map.of(
                "username", "nexora_admin",
                "password", "wrong-pass"
        ));

        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/auth/login")
                            .with(req -> { req.setRemoteAddr("198.51.100.99"); return req; })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(badBody))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error").value("Invalid username or password"));
        }

        String validBody = objectMapper.writeValueAsString(Map.of(
                "username", "nexora_admin",
                "password", "StrongSecret#2026"
        ));

        mockMvc.perform(post("/api/auth/login")
                        .with(req -> { req.setRemoteAddr("198.51.100.99"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isTooManyRequests());

        mockMvc.perform(post("/api/auth/login")
                        .with(req -> { req.setRemoteAddr("203.0.113.44"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value("mock-jwt-token"));
    }

    @Test
    void anonymousCallersCannotAccessDraftsOrInternalAuthDiagnosticsAndAdminCan() throws Exception {
        mockMvc.perform(get("/api/articles"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].slug").value("public-ai-post"));

        mockMvc.perform(get("/api/articles/secret-draft-post"))
                .andExpect(status().isNotFound());
        verify(articleRepository, never()).save(draftArticle);

        mockMvc.perform(get("/api/articles/search").param("query", "secret"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        // Protected audit endpoint returns generic Unauthorized without leaking JWT internals + sets security headers
        mockMvc.perform(get("/api/admin/security/events")
                        .header("Authorization", "Bearer invalid.jwt.token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));

        // Authenticated admin sees all articles (published + drafts) and can inspect honeypot audit log
        mockMvc.perform(get("/api/articles")
                        .header("Authorization", "Bearer valid-admin-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));

        mockMvc.perform(get("/api/admin/security/events")
                        .header("Authorization", "Bearer valid-admin-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recentEvents").isArray());
    }

    @Test
    void logoutRevokesJwtAndAuthMeRequiresValidToken() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer logout-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("nexora_admin"));

        mockMvc.perform(post("/api/auth/logout")
                        .header("Authorization", "Bearer logout-jwt"))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer logout-jwt"))
                .andExpect(status().isUnauthorized());
    }

    private static byte[] createValidPngBytes() throws Exception {
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", baos);
        return baos.toByteArray();
    }

    @Test
    void uploadRejectsSvgAndAcceptsPngAndViewsAreThrottledPerIp() throws Exception {
        MockMultipartFile svgFile = new MockMultipartFile(
                "file", "evil.svg", "image/svg+xml", "<svg onload=alert(1)/>".getBytes());

        mockMvc.perform(multipart("/api/admin/upload")
                        .file(svgFile)
                        .header("Authorization", "Bearer valid-admin-jwt"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("Unsupported")));

        MockMultipartFile spoofedPng = new MockMultipartFile(
                "file", "spoof.png", "image/png", new byte[]{1, 2, 3, 4});

        mockMvc.perform(multipart("/api/admin/upload")
                        .file(spoofedPng)
                        .header("Authorization", "Bearer valid-admin-jwt"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("Invalid or spoofed")));

        MockMultipartFile pngFile = new MockMultipartFile(
                "file", "photo.png", "image/png", createValidPngBytes());

        mockMvc.perform(multipart("/api/admin/upload")
                        .file(pngFile)
                        .header("Authorization", "Bearer valid-admin-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("https://res.cloudinary.com/demo/image/upload/test.png"));

        mockMvc.perform(get("/api/articles/public-ai-post")
                        .with(req -> { req.setRemoteAddr("203.0.113.10"); return req; }))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/articles/public-ai-post")
                        .with(req -> { req.setRemoteAddr("203.0.113.10"); return req; }))
                .andExpect(status().isOk());

        verify(articleRepository, times(1)).incrementViews(1L);
        verify(articleRepository, never()).save(publishedArticle);
    }

    @Test
    void readerRoleCannotAccessAdminEndpointsMutateArticlesOrSeeDrafts() throws Exception {
        mockMvc.perform(get("/api/admin/security/events")
                        .header("Authorization", "Bearer valid-user-jwt"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Forbidden"));

        MockMultipartFile pngFile = new MockMultipartFile(
                "file", "photo.png", "image/png", new byte[]{1, 2, 3, 4});
        mockMvc.perform(multipart("/api/admin/upload")
                        .file(pngFile)
                        .header("Authorization", "Bearer valid-user-jwt"))
                .andExpect(status().isForbidden());

        String articleJson = objectMapper.writeValueAsString(Map.of(
                "title", "Unauthorized Post",
                "slug", "unauthorized-post",
                "content", "Should fail"
        ));
        mockMvc.perform(post("/api/articles")
                        .header("Authorization", "Bearer valid-user-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(articleJson))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/articles/1")
                        .header("Authorization", "Bearer valid-user-jwt"))
                .andExpect(status().isForbidden());

        // Readers only receive PUBLISHED articles and cannot view or search drafts
        mockMvc.perform(get("/api/articles")
                        .header("Authorization", "Bearer valid-user-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].slug").value("public-ai-post"));

        mockMvc.perform(get("/api/articles/secret-draft-post")
                        .header("Authorization", "Bearer valid-user-jwt"))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/articles/search").param("query", "secret")
                        .header("Authorization", "Bearer valid-user-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer valid-user-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("reader_alice"))
                .andExpect(jsonPath("$.role").value("USER"));
    }

    @Test
    void tokenWithoutValidRoleClaimFailsClosed() throws Exception {
        mockMvc.perform(get("/api/admin/security/events")
                        .header("Authorization", "Bearer legacy-no-role-jwt"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer legacy-no-role-jwt"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void healthEndpointIsPublicWhileSensitiveActuatorPathsRemainHoneypots() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/actuator/heapdump")
                        .with(req -> { req.setRemoteAddr("198.51.100.155"); return req; }))
                .andExpect(status().isNotFound());

        assertTrue(loginSecurityService.isQuarantined("198.51.100.155"));
    }

    @Test
    void readerRegistrationAndUserLoginEnforceValidationHoneypotAndRoleUserJwt() throws Exception {
        ReaderUser savedUser = new ReaderUser();
        savedUser.setId(10L);
        savedUser.setUsername("alex_dev");
        savedUser.setUsernameNormalized("alex_dev");
        savedUser.setPasswordHash(passwordEncoder.encode("StrongReader#2026"));

        when(readerUserRepository.existsByUsernameNormalized("alex_dev")).thenReturn(false);
        when(readerUserRepository.save(any(ReaderUser.class))).thenReturn(savedUser);
        when(jwtUtil.generateToken("alex_dev", SecurityRoles.USER)).thenReturn("mock-reader-jwt");
        when(readerUserRepository.findByUsernameNormalized("alex_dev")).thenReturn(Optional.of(savedUser));

        // 1. Weak password rejected
        mockMvc.perform(post("/api/auth/register")
                        .with(req -> { req.setRemoteAddr("198.51.100.201"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "alex_dev",
                                "password", "short"
                        ))))
                .andExpect(status().isBadRequest());

        // 2. Honeypot trap on registration quarantines bot IP
        mockMvc.perform(post("/api/auth/register")
                        .with(req -> { req.setRemoteAddr("198.51.100.202"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "bot_user",
                                "password", "StrongReader#2026",
                                "website", "https://spam.invalid"
                        ))))
                .andExpect(status().isBadRequest());
        assertTrue(loginSecurityService.isQuarantined("198.51.100.202"));

        // 3. Valid registration creates reader & returns USER JWT
        mockMvc.perform(post("/api/auth/register")
                        .with(req -> { req.setRemoteAddr("198.51.100.203"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "alex_dev",
                                "password", "StrongReader#2026"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").value("mock-reader-jwt"));

        // 4. Duplicate username & duplicate email return identical generic 409 message (no enumeration)
        when(readerUserRepository.existsByUsernameNormalized("alex_dev")).thenReturn(true);
        mockMvc.perform(post("/api/auth/register")
                        .with(req -> { req.setRemoteAddr("198.51.100.204"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "Alex_Dev",
                                "password", "StrongReader#2026"
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Unable to create account with the provided username or email."));

        ReaderUser existingByEmail = new ReaderUser();
        existingByEmail.setId(99L);
        when(readerUserRepository.existsByUsernameNormalized("brand_new_user")).thenReturn(false);
        when(readerUserRepository.findByEmailIgnoreCase("taken@nexora.dev")).thenReturn(Optional.of(existingByEmail));
        mockMvc.perform(post("/api/auth/register")
                        .with(req -> { req.setRemoteAddr("198.51.100.207"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "brand_new_user",
                                "email", "taken@nexora.dev",
                                "password", "StrongReader#2026"
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Unable to create account with the provided username or email."));

        // 5. Reader login succeeds with USER JWT and rejects wrong password
        mockMvc.perform(post("/api/auth/user/login")
                        .with(req -> { req.setRemoteAddr("198.51.100.205"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "Alex_Dev",
                                "password", "wrong-password"
                        ))))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/auth/user/login")
                        .with(req -> { req.setRemoteAddr("198.51.100.206"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "Alex_Dev",
                                "password", "StrongReader#2026"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value("mock-reader-jwt"));
    }

    @Test
    void readerCannotRegisterAdminOrReservedUsernameAndArticleRejectsUnsafeImagePath() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .with(req -> { req.setRemoteAddr("198.51.100.210"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "Nexora_Admin",
                                "password", "StrongReader#2026"
                        ))))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/auth/register")
                        .with(req -> { req.setRemoteAddr("198.51.100.211"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "admin",
                                "password", "StrongReader#2026"
                        ))))
                .andExpect(status().isConflict());

        String unsafeArticle = objectMapper.writeValueAsString(Map.of(
                "title", "Unsafe Image Article",
                "slug", "unsafe-image-article",
                "content", "Body",
                "imagePath", "javascript:alert(1)"
        ));
        mockMvc.perform(post("/api/articles")
                        .header("Authorization", "Bearer valid-admin-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(unsafeArticle))
                .andExpect(status().isBadRequest());
    }

    @Test
    void cookieSessionSetsHttpOnlyCookieAndEnforcesCsrfHeaderOnStateChangingRequests() throws Exception {
        String validBody = objectMapper.writeValueAsString(Map.of(
                "username", "nexora_admin",
                "password", "StrongSecret#2026"
        ));

        var loginResult = mockMvc.perform(post("/api/auth/login")
                        .with(req -> { req.setRemoteAddr("198.51.100.220"); return req; })
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Nexora-CSRF", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.token").doesNotExist())
                .andExpect(header().string("Set-Cookie", containsString("nexora_session=mock-jwt-token")))
                .andExpect(header().string("Set-Cookie", containsString("HttpOnly")))
                .andExpect(header().string("Set-Cookie", containsString("Secure")))
                .andReturn();

        assertNotNull(loginResult.getResponse().getHeader("Set-Cookie"));

        jakarta.servlet.http.Cookie adminCookie = new jakarta.servlet.http.Cookie("nexora_session", "valid-admin-jwt");
        jakarta.servlet.http.Cookie csrfCookie = new jakarta.servlet.http.Cookie("nexora_csrf", "random-csrf-token-xyz");

        // GET succeeds with HttpOnly cookie alone
        mockMvc.perform(get("/api/auth/me").cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("nexora_admin"))
                .andExpect(jsonPath("$.role").value("ADMIN"));

        // Unsafe POST with cookie but without X-Nexora-CSRF header must fail with 403
        String articleJson = objectMapper.writeValueAsString(Map.of(
                "title", "CSRF Test Post",
                "slug", "csrf-test-post",
                "content", "Body"
        ));
        mockMvc.perform(post("/api/articles")
                        .cookie(adminCookie, csrfCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(articleJson))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error", containsString("CSRF")));

        // Unsafe POST with cookie + static dummy header ("1") not matching nexora_csrf cookie must ALSO fail with 403
        mockMvc.perform(post("/api/articles")
                        .cookie(adminCookie, csrfCookie)
                        .header("X-Nexora-CSRF", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(articleJson))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error", containsString("CSRF")));

        // Unsafe POST with cookie + matching X-Nexora-CSRF passes authentication and reaches controller
        when(articleRepository.save(any(Article.class))).thenAnswer(inv -> inv.getArgument(0));
        mockMvc.perform(post("/api/articles")
                        .cookie(adminCookie, csrfCookie)
                        .header("X-Nexora-CSRF", "random-csrf-token-xyz")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(articleJson))
                .andExpect(status().isOk());

        // Logout with cookie + matching CSRF revokes token and clears cookie
        jakarta.servlet.http.Cookie logoutCookie = new jakarta.servlet.http.Cookie("nexora_session", "logout-jwt");
        mockMvc.perform(post("/api/auth/logout")
                        .cookie(logoutCookie, csrfCookie)
                        .header("X-Nexora-CSRF", "random-csrf-token-xyz"))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Set-Cookie", containsString("Max-Age=0")));

        mockMvc.perform(get("/api/auth/me").cookie(logoutCookie))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void articlesSummaryAndSitemapEndpointsAvoidFullContentPayload() throws Exception {
        publishedArticle.setContent("[{\"id\":\"1\",\"type\":\"paragraph\",\"text\":\"Very large article body\"}]");

        mockMvc.perform(get("/api/articles").param("summary", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].slug").value("public-ai-post"))
                .andExpect(jsonPath("$[0].content").value("[]"));

        // Managed entity content was not mutated by summary copy
        assertTrue(publishedArticle.getContent().contains("Very large article body"));

        com.nexora.backend.repository.ArticleRepository.SitemapProjection projection =
                mock(com.nexora.backend.repository.ArticleRepository.SitemapProjection.class);
        when(projection.getSlug()).thenReturn("public-ai-post");
        when(projection.getDate()).thenReturn(LocalDate.of(2026, 12, 15));
        when(articleRepository.findPublishedSitemapEntries(ArticleStatus.PUBLISHED))
                .thenReturn(List.of(projection));

        mockMvc.perform(get("/api/articles/sitemap"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].slug").value("public-ai-post"))
                .andExpect(jsonPath("$[0].status").value("PUBLISHED"))
                .andExpect(jsonPath("$[0].content").doesNotExist());

        // Public GET /api/articles without ?summary=true also omits full article bodies
        mockMvc.perform(get("/api/articles"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].content").value("[]"));

        // Gmail callback is no longer permitAll; unauthenticated requests fail closed with 401
        mockMvc.perform(get("/api/admin/gmail/callback").param("code", "abc").param("state", "xyz"))
                .andExpect(status().isUnauthorized());

        // Reserved or invalid article slugs are rejected with 400
        String reservedSlugArticle = objectMapper.writeValueAsString(Map.of(
                "title", "Reserved Slug",
                "slug", "sitemap",
                "content", "Body"
        ));
        mockMvc.perform(post("/api/articles")
                        .header("Authorization", "Bearer valid-admin-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reservedSlugArticle))
                .andExpect(status().isBadRequest());

        String invalidSlugArticle = objectMapper.writeValueAsString(Map.of(
                "title", "Invalid Slug",
                "slug", "Bad Slug!",
                "content", "Body"
        ));
        mockMvc.perform(post("/api/articles")
                        .header("Authorization", "Bearer valid-admin-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidSlugArticle))
                .andExpect(status().isBadRequest());

        // Registration cap blocks >5 registrations/hour from the same IP
        when(readerUserRepository.existsByUsernameNormalized(anyString())).thenReturn(false);
        when(readerUserRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(jwtUtil.generateToken(anyString(), eq(SecurityRoles.USER))).thenReturn("reg-jwt");
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/auth/register")
                            .with(req -> { req.setRemoteAddr("198.51.100.245"); return req; })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "username", "rate_user_" + i,
                                    "password", "StrongReader#2026"
                            ))))
                    .andExpect(status().isCreated());
        }
        mockMvc.perform(post("/api/auth/register")
                        .with(req -> { req.setRemoteAddr("198.51.100.245"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "rate_user_6",
                                "password", "StrongReader#2026"
                        ))))
                .andExpect(status().isTooManyRequests());

        // On PostgreSQL, an empty tsvector search result must NOT fall back to full-table LIKE scan
        ArticleController controller = new ArticleController();
        javax.sql.DataSource pgDataSource = mock(javax.sql.DataSource.class);
        java.sql.Connection pgConn = mock(java.sql.Connection.class);
        java.sql.DatabaseMetaData pgMeta = mock(java.sql.DatabaseMetaData.class);
        when(pgDataSource.getConnection()).thenReturn(pgConn);
        when(pgConn.getMetaData()).thenReturn(pgMeta);
        when(pgMeta.getDatabaseProductName()).thenReturn("PostgreSQL");

        ArticleRepository isolatedRepo = mock(ArticleRepository.class);
        when(isolatedRepo.searchPublishedByKeywords(eq("PUBLISHED"), eq(-1L), anyString(), eq(25)))
                .thenReturn(List.of());
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "articleRepository", isolatedRepo);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "dataSource", pgDataSource);

        org.springframework.mock.web.MockHttpServletRequest searchReq =
                new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/articles/search");
        searchReq.setRemoteAddr("198.51.100.249");
        List<Article> emptyRes = controller.searchArticles("nonexistentterm", searchReq);
        assertTrue(emptyRes.isEmpty());
        verify(isolatedRepo, never()).searchByStatusAndQuery(any(), anyString(), any());

        // Reader login uses checkLoginAllowed (10/min), NOT the 5/hour registration quota
        ReaderUser loginUser = new ReaderUser();
        loginUser.setId(11L);
        loginUser.setUsername("alex_login_test");
        loginUser.setUsernameNormalized("alex_login_test");
        loginUser.setPasswordHash(passwordEncoder.encode("StrongReader#2026"));
        when(readerUserRepository.findByUsernameNormalized("alex_login_test")).thenReturn(Optional.of(loginUser));
        when(readerUserRepository.save(loginUser)).thenReturn(loginUser);
        when(jwtUtil.generateToken("alex_login_test", SecurityRoles.USER)).thenReturn("login-test-jwt");
        for (int i = 0; i < 6; i++) {
            mockMvc.perform(post("/api/auth/user/login")
                            .with(req -> { req.setRemoteAddr("198.51.100.246"); return req; })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "username", "alex_login_test",
                                    "password", "StrongReader#2026"
                            ))))
                    .andExpect(status().isOk());
        }

        // Updating an article must preserve sanitized metaTitle and metaDescription
        when(articleRepository.findById(1L)).thenReturn(Optional.of(publishedArticle));
        when(articleRepository.save(any(Article.class))).thenAnswer(inv -> inv.getArgument(0));
        mockMvc.perform(put("/api/articles/1")
                        .header("Authorization", "Bearer valid-admin-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Updated Title",
                                "slug", "public-ai-post",
                                "content", "Updated body",
                                "metaTitle", "<script>alert(1)</script>Meta",
                                "metaDescription", "<svg onload=alert(2)>Desc"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.metaTitle", not(containsString("<script>"))))
                .andExpect(jsonPath("$.metaDescription", not(containsString("onload="))));
    }
}
