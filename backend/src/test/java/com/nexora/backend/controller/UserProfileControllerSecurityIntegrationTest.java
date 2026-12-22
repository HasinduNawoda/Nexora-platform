package com.nexora.backend.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexora.backend.config.SecurityConfig;
import com.nexora.backend.entity.*;
import com.nexora.backend.exception.GlobalExceptionHandler;
import com.nexora.backend.repository.ArticleCommentRepository;
import com.nexora.backend.repository.ArticleRepository;
import com.nexora.backend.repository.ReaderUserRepository;
import com.nexora.backend.repository.UserArticleInteractionRepository;
import com.nexora.backend.repository.UserArticleStateRepository;
import com.nexora.backend.repository.UserPreferenceRepository;
import com.nexora.backend.security.JwtFilter;
import com.nexora.backend.security.JwtUtil;
import com.nexora.backend.security.SecurityRoles;
import com.nexora.backend.security.TokenRevocationService;
import com.nexora.backend.service.CloudinaryService;
import com.nexora.backend.service.UserProfileRateLimiter;
import com.nexora.backend.service.UserProfileService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = UserProfileController.class)
@Import({
        SecurityConfig.class,
        JwtFilter.class,
        TokenRevocationService.class,
        GlobalExceptionHandler.class,
        UserProfileService.class,
        UserProfileRateLimiter.class
})
class UserProfileControllerSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private TokenRevocationService tokenRevocationService;

    @MockitoBean
    private JwtUtil jwtUtil;

    @MockitoBean
    private ReaderUserRepository readerUserRepository;

    @MockitoBean
    private UserArticleInteractionRepository interactionRepository;

    @MockitoBean
    private UserArticleStateRepository stateRepository;

    @MockitoBean
    private ArticleCommentRepository commentRepository;

    @MockitoBean
    private ArticleRepository articleRepository;

    @MockitoBean
    private UserPreferenceRepository userPreferenceRepository;

    @MockitoBean
    private CloudinaryService cloudinaryService;

    private ReaderUser alice;

    @BeforeEach
    void setUp() {
        when(jwtUtil.isTokenValid("alice-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("alice-jwt")).thenReturn("alice");
        when(jwtUtil.extractRole("alice-jwt")).thenReturn(SecurityRoles.USER);

        when(jwtUtil.isTokenValid("admin-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("admin-jwt")).thenReturn("nexora_admin");
        when(jwtUtil.extractRole("admin-jwt")).thenReturn(SecurityRoles.ADMIN);

        alice = new ReaderUser();
        alice.setId(1L);
        alice.setUsername("alice");
        alice.setUsernameNormalized("alice");
        alice.setEmail("alice@nexora.dev");
        alice.setPasswordHash(passwordEncoder.encode("oldpass123"));
        alice.setCreatedAt(Instant.parse("2026-04-01T10:00:00Z"));

        when(readerUserRepository.findByUsernameNormalized("alice")).thenReturn(Optional.of(alice));
        when(readerUserRepository.save(any(ReaderUser.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void profileRequiresReaderRoleAndAdminIsForbidden() throws Exception {
        mockMvc.perform(get("/api/user/profile"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/user/profile")
                        .header("Authorization", "Bearer admin-jwt"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/user/profile")
                        .header("Authorization", "Bearer alice-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("alice"))
                .andExpect(jsonPath("$.email").value("alice@nexora.dev"));
    }

    @Test
    void updateProfileUpdatesAndValidatesEmail() throws Exception {
        mockMvc.perform(put("/api/user/profile")
                        .header("Authorization", "Bearer alice-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", "not-an-email"))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(put("/api/user/profile")
                        .header("Authorization", "Bearer alice-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", "Alice.New@Example.com"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("alice.new@example.com"));
    }

    @Test
    void uploadAvatarValidatesMagicBytesAndSupportsReset() throws Exception {
        MockMultipartFile spoofed = new MockMultipartFile(
                "file", "evil.png", "image/png", "<svg>xss</svg>".getBytes()
        );
        mockMvc.perform(multipart("/api/user/profile/avatar")
                        .file(spoofed)
                        .header("Authorization", "Bearer alice-jwt"))
                .andExpect(status().isBadRequest());

        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", baos);
        byte[] pngWithTrailingJunk = java.util.Arrays.copyOf(baos.toByteArray(), baos.size() + 16);
        System.arraycopy("<script>evil</script>".getBytes(), 0, pngWithTrailingJunk, baos.size(), 16);

        MockMultipartFile validPng = new MockMultipartFile(
                "file", "avatar.png", "image/png", pngWithTrailingJunk
        );
        var uploadResult = mockMvc.perform(multipart("/api/user/profile/avatar")
                        .file(validPng)
                        .header("Authorization", "Bearer alice-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatarUrl", startsWith("data:image/png;base64,")))
                .andReturn();

        String encoded = objectMapper.readTree(uploadResult.getResponse().getContentAsString()).path("avatarUrl").asText();
        byte[] decodedStored = java.util.Base64.getDecoder().decode(encoded.substring("data:image/png;base64,".length()));
        assertTrue(!new String(decodedStored, java.nio.charset.StandardCharsets.UTF_8).contains("<script>"));

        mockMvc.perform(delete("/api/user/profile/avatar")
                        .header("Authorization", "Bearer alice-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatarUrl").doesNotExist());
    }

    @Test
    void readingHistoryDeduplicatesAndMergesCompletionState() throws Exception {
        Category ai = new Category();
        ai.setId(1L);
        ai.setName("AI");

        Article article = new Article();
        article.setId(50L);
        article.setTitle("Scaling RAG Pipelines");
        article.setSlug("scaling-rag-pipelines");
        article.setExcerpt("Production vector patterns.");
        article.setAuthor("Hasindu");
        article.setStatus(ArticleStatus.PUBLISHED);
        article.setDate(LocalDate.of(2026, 4, 15));
        article.setReadTime("6 min");
        article.setViews(120L);
        article.setCommentCount(3L);
        article.setCategories(List.of(ai, ai, ai));

        UserArticleInteraction complete = new UserArticleInteraction();
        complete.setUser(alice);
        complete.setArticle(article);
        complete.setEventType(InteractionType.READ_COMPLETE);
        complete.setScrollPercent(96);
        complete.setDwellSeconds(140);
        complete.setCreatedAt(Instant.parse("2026-04-16T10:05:00Z"));

        UserArticleInteraction click = new UserArticleInteraction();
        click.setUser(alice);
        click.setArticle(article);
        click.setEventType(InteractionType.CLICK);
        click.setCreatedAt(Instant.parse("2026-04-16T10:00:00Z"));

        when(interactionRepository.findRecentPublishedHistory(eq(1L), any(), any(Pageable.class)))
                .thenReturn(List.of(complete, click));

        mockMvc.perform(get("/api/user/history")
                        .header("Authorization", "Bearer alice-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].slug").value("scaling-rag-pipelines"))
                .andExpect(jsonPath("$.items[0].completed").value(true))
                .andExpect(jsonPath("$.items[0].scrollPercent").value(96))
                .andExpect(jsonPath("$.items[0].commentCount").value(3))
                .andExpect(jsonPath("$.items[0].categories", hasSize(1)));
    }

    @Test
    void changePasswordVerifiesCurrentPasswordRotatesTokenVersionAndRateLimits() throws Exception {
        when(jwtUtil.isTokenValid("alice-pw-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("alice-pw-jwt")).thenReturn("alice");
        when(jwtUtil.extractRole("alice-pw-jwt")).thenReturn(SecurityRoles.USER);
        when(jwtUtil.extractExpirationMillis("alice-pw-jwt"))
                .thenReturn(System.currentTimeMillis() + 60_000L);
        when(jwtUtil.generateToken("alice", SecurityRoles.USER, 1)).thenReturn("alice-v1-jwt");

        mockMvc.perform(post("/api/user/profile/password")
                        .header("Authorization", "Bearer admin-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "currentPassword", "oldpass123",
                                "newPassword", "newpass456"
                        ))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/user/profile/password")
                        .header("Authorization", "Bearer alice-pw-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "currentPassword", "wrongpass",
                                "newPassword", "NewPass456"
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/user/profile/password")
                        .header("Authorization", "Bearer alice-pw-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "currentPassword", "oldpass123",
                                "newPassword", "short"
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/user/profile/password")
                        .header("Authorization", "Bearer alice-pw-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "currentPassword", "oldpass123",
                                "newPassword", "NewPass456"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Password updated"))
                .andExpect(jsonPath("$.token").value("alice-v1-jwt"));

        assertTrue(passwordEncoder.matches("NewPass456", alice.getPasswordHash()));
        assertEquals(1, alice.getTokenVersion());
        assertTrue(tokenRevocationService.isRevoked("alice-pw-jwt"));

        // Stale v0 token is rejected by JwtFilter because alice.tokenVersion is now 1
        when(jwtUtil.isTokenValid("alice-stale-v0")).thenReturn(true);
        when(jwtUtil.extractUsername("alice-stale-v0")).thenReturn("alice");
        when(jwtUtil.extractRole("alice-stale-v0")).thenReturn(SecurityRoles.USER);
        when(jwtUtil.extractTokenVersion("alice-stale-v0")).thenReturn(0);
        mockMvc.perform(get("/api/user/profile")
                        .header("Authorization", "Bearer alice-stale-v0"))
                .andExpect(status().isUnauthorized());

        // Per-user password rate limit blocks brute-force bursts after 5 attempts
        ReaderUser limited = new ReaderUser();
        limited.setId(99L);
        limited.setUsername("ratelimit_user");
        limited.setUsernameNormalized("ratelimit_user");
        limited.setPasswordHash(passwordEncoder.encode("secret1234"));
        when(readerUserRepository.findByUsernameNormalized("ratelimit_user")).thenReturn(Optional.of(limited));
        when(jwtUtil.isTokenValid("limited-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("limited-jwt")).thenReturn("ratelimit_user");
        when(jwtUtil.extractRole("limited-jwt")).thenReturn(SecurityRoles.USER);

        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/user/profile/password")
                            .header("Authorization", "Bearer limited-jwt")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "currentPassword", "wrong" + i,
                                    "newPassword", "NewPass456"
                            ))))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(post("/api/user/profile/password")
                        .header("Authorization", "Bearer limited-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "currentPassword", "secret1234",
                                "newPassword", "NewPass456"
                        ))))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void likesAndCommentsActivityEndpointsReturnPublishedItemsOnlyForReader() throws Exception {
        Category ai = new Category();
        ai.setId(1L);
        ai.setName("AI");

        Article article = new Article();
        article.setId(77L);
        article.setTitle("Understanding Agentic Workflows");
        article.setSlug("understanding-agentic-workflows");
        article.setExcerpt("Practical patterns.");
        article.setStatus(ArticleStatus.PUBLISHED);
        article.setDate(LocalDate.of(2026, 4, 15));
        article.setReadTime("5 min");
        article.setViews(42L);
        article.setCommentCount(1L);
        article.setCategories(List.of(ai, ai));

        UserArticleState likedState = new UserArticleState();
        likedState.setUser(alice);
        likedState.setArticle(article);
        likedState.setLiked(true);
        likedState.setUpdatedAt(Instant.parse("2026-04-16T12:00:00Z"));

        ArticleComment comment = new ArticleComment();
        comment.setId(300L);
        comment.setArticle(article);
        comment.setReaderUser(alice);
        comment.setAuthorUsername("alice");
        comment.setAuthorRole(SecurityRoles.USER);
        comment.setBody("Clear explanation!");
        comment.setCreatedAt(Instant.parse("2026-04-16T12:30:00Z"));

        when(stateRepository.findPublishedLikesByUserId(eq(1L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(likedState)));
        when(commentRepository.findPublishedByReaderUserId(eq(1L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(comment)));

        mockMvc.perform(get("/api/user/likes")
                        .header("Authorization", "Bearer alice-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].slug").value("understanding-agentic-workflows"))
                .andExpect(jsonPath("$.items[0].categories", hasSize(1)));

        mockMvc.perform(get("/api/user/comments")
                        .header("Authorization", "Bearer alice-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].articleSlug").value("understanding-agentic-workflows"))
                .andExpect(jsonPath("$.items[0].body").value("Clear explanation!"));
    }

    @Test
    void feedSettingsAndResetDismissedWorkForReader() throws Exception {
        UserPreference pref = new UserPreference();
        pref.setId(1L);
        pref.setUser(alice);

        when(userPreferenceRepository.findByUserId(1L)).thenReturn(Optional.of(pref));
        when(userPreferenceRepository.save(any(UserPreference.class))).thenAnswer(inv -> inv.getArgument(0));
        when(stateRepository.countByUserIdAndDismissedTrue(1L)).thenReturn(3L);
        when(stateRepository.clearDismissedByUserId(1L)).thenReturn(3);

        mockMvc.perform(get("/api/user/feed-settings")
                        .header("Authorization", "Bearer alice-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emaWidgetEnabled").value(true))
                .andExpect(jsonPath("$.highlightAskEnabled").value(true))
                .andExpect(jsonPath("$.readingFontSize").value("STANDARD"))
                .andExpect(jsonPath("$.dismissedCount").value(3));

        mockMvc.perform(put("/api/user/feed-settings")
                        .header("Authorization", "Bearer alice-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "emaWidgetEnabled", false,
                                "highlightAskEnabled", false,
                                "readingFontSize", "LARGE"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emaWidgetEnabled").value(false))
                .andExpect(jsonPath("$.highlightAskEnabled").value(false))
                .andExpect(jsonPath("$.readingFontSize").value("LARGE"));

        mockMvc.perform(post("/api/user/feed/reset-dismissed")
                        .header("Authorization", "Bearer alice-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cleared").value(3));
    }

    @Test
    void deleteAccountRequiresPasswordCleansUpDataUpdatesCommentCountsAndRevokesToken() throws Exception {
        when(jwtUtil.isTokenValid("alice-delete-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("alice-delete-jwt")).thenReturn("alice");
        when(jwtUtil.extractRole("alice-delete-jwt")).thenReturn(SecurityRoles.USER);

        mockMvc.perform(post("/api/user/profile/delete")
                        .header("Authorization", "Bearer admin-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("password", "oldpass123"))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/user/profile/delete")
                        .header("Authorization", "Bearer alice-delete-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("password", "wrongpass"))))
                .andExpect(status().isBadRequest());
        verify(readerUserRepository, never()).delete(any());

        Article article = new Article();
        article.setId(88L);
        article.setCommentCount(1L);

        ArticleComment userComment = new ArticleComment();
        userComment.setId(500L);
        userComment.setArticle(article);
        userComment.setReaderUser(alice);

        UserPreference pref = new UserPreference();
        pref.setId(1L);
        pref.setUser(alice);

        when(commentRepository.findByReaderUserId(1L)).thenReturn(List.of(userComment));
        when(commentRepository.countByArticleId(88L)).thenReturn(0L);
        when(userPreferenceRepository.findByUserId(1L)).thenReturn(Optional.of(pref));
        when(jwtUtil.extractExpirationMillis("alice-delete-jwt"))
                .thenReturn(System.currentTimeMillis() + 60_000L);

        mockMvc.perform(post("/api/user/profile/delete")
                        .header("Authorization", "Bearer alice-delete-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("password", "oldpass123"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Account deleted"));

        verify(commentRepository).deleteAllInBatch(List.of(userComment));
        verify(interactionRepository).deleteByUserId(1L);
        verify(stateRepository).deleteByUserId(1L);
        verify(userPreferenceRepository).delete(pref);
        verify(readerUserRepository).delete(alice);
        assertEquals(0L, article.getCommentCount());
        assertTrue(tokenRevocationService.isRevoked("alice-delete-jwt"));
    }
}
