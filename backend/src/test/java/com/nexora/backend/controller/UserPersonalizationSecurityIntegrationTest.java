package com.nexora.backend.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexora.backend.config.SecurityConfig;
import com.nexora.backend.entity.*;
import com.nexora.backend.exception.GlobalExceptionHandler;
import com.nexora.backend.repository.*;
import com.nexora.backend.security.JwtFilter;
import com.nexora.backend.security.JwtUtil;
import com.nexora.backend.security.SecurityRoles;
import com.nexora.backend.security.TokenRevocationService;
import com.nexora.backend.service.UserEventRateLimiter;
import com.nexora.backend.service.UserPersonalizationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = UserController.class)
@Import({
        SecurityConfig.class,
        JwtFilter.class,
        TokenRevocationService.class,
        GlobalExceptionHandler.class,
        UserPersonalizationService.class,
        UserEventRateLimiter.class
})
class UserPersonalizationSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private JwtUtil jwtUtil;

    @MockitoBean
    private ReaderUserRepository readerUserRepository;

    @MockitoBean
    private UserPreferenceRepository userPreferenceRepository;

    @MockitoBean
    private CategoryRepository categoryRepository;

    @MockitoBean
    private ArticleRepository articleRepository;

    @MockitoBean
    private UserArticleInteractionRepository interactionRepository;

    @MockitoBean
    private UserArticleStateRepository stateRepository;

    private ReaderUser reader;
    private Article publishedArticle;
    private Category aiCategory;

    @BeforeEach
    void setUp() {
        when(jwtUtil.isTokenValid("reader-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("reader-jwt")).thenReturn("alice");
        when(jwtUtil.extractRole("reader-jwt")).thenReturn(SecurityRoles.USER);

        when(jwtUtil.isTokenValid("admin-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("admin-jwt")).thenReturn("nexora_admin");
        when(jwtUtil.extractRole("admin-jwt")).thenReturn(SecurityRoles.ADMIN);

        reader = new ReaderUser();
        reader.setId(5L);
        reader.setUsername("alice");
        reader.setUsernameNormalized("alice");

        aiCategory = new Category();
        aiCategory.setId(1L);
        aiCategory.setName("AI");

        publishedArticle = new Article();
        publishedArticle.setId(100L);
        publishedArticle.setSlug("ai-agents-2026");
        publishedArticle.setTitle("AI Agents 2026");
        publishedArticle.setExcerpt("Overview");
        publishedArticle.setDate(LocalDate.of(2026, 12, 16));
        publishedArticle.setReadTime("5 min");
        publishedArticle.setViews(42L);
        publishedArticle.setStatus(ArticleStatus.PUBLISHED);
        publishedArticle.setCategories(List.of(aiCategory));

        when(readerUserRepository.findByUsernameNormalized("alice")).thenReturn(Optional.of(reader));
        when(categoryRepository.findAllById(any())).thenReturn(List.of(aiCategory));
        when(articleRepository.findByIdAndStatus(100L, ArticleStatus.PUBLISHED))
                .thenReturn(Optional.of(publishedArticle));
        when(articleRepository.findByIdAndStatus(999L, ArticleStatus.PUBLISHED))
                .thenReturn(Optional.empty());
        when(articleRepository.findByIdInAndStatus(any(), eq(ArticleStatus.PUBLISHED)))
                .thenReturn(List.of(publishedArticle));
        when(userPreferenceRepository.save(any(UserPreference.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(stateRepository.save(any(UserArticleState.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(interactionRepository.save(any(UserArticleInteraction.class)))
                .thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void enforcesRoleUserAccessAndRejectsAnonymousOrAdminTokens() throws Exception {
        mockMvc.perform(get("/api/user/preferences"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/user/preferences")
                        .header("Authorization", "Bearer admin-jwt"))
                .andExpect(status().isForbidden());
    }

    @Test
    void readerCanUpdatePreferencesAndRecordInteractionsOnPublishedArticlesOnly() throws Exception {
        UserPreference initialPref = new UserPreference();
        initialPref.setUser(reader);
        when(userPreferenceRepository.findByUserId(5L)).thenReturn(Optional.of(initialPref));

        String prefPayload = objectMapper.writeValueAsString(Map.of(
                "categoryIds", List.of(1L),
                "preferredDepth", "DEEP_DIVE",
                "preferredTechLevel", "PRACTITIONER",
                "preferredMediaFormat", "TEXT_FOCUSED",
                "onboardingCompleted", true
        ));

        mockMvc.perform(put("/api/user/preferences")
                        .header("Authorization", "Bearer reader-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(prefPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryNames[0]").value("AI"))
                .andExpect(jsonPath("$.preferredDepth").value("DEEP_DIVE"))
                .andExpect(jsonPath("$.preferredTechLevel").value("PRACTITIONER"))
                .andExpect(jsonPath("$.onboardingCompleted").value(true));

        when(stateRepository.findByUserIdAndArticleId(5L, 100L)).thenReturn(Optional.empty());

        mockMvc.perform(post("/api/user/events")
                        .header("Authorization", "Bearer reader-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "articleId", 100L,
                                "eventType", "BOOKMARK"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.articleId").value(100))
                .andExpect(jsonPath("$.bookmarked").value(true));

        // Draft or missing article must return 404
        mockMvc.perform(post("/api/user/events")
                        .header("Authorization", "Bearer reader-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "articleId", 999L,
                                "eventType", "CLICK"
                        ))))
                .andExpect(status().isNotFound());
    }

    @Test
    void validatesTelemetryBoundsAndBatchLimitsAndListsBookmarks() throws Exception {
        // Invalid scrollPercent > 100
        mockMvc.perform(post("/api/user/events")
                        .header("Authorization", "Bearer reader-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "articleId", 100L,
                                "eventType", "READ_COMPLETE",
                                "scrollPercent", 150
                        ))))
                .andExpect(status().isBadRequest());

        // Oversized batch > 30 events
        List<Map<String, Object>> tooManyEvents = new ArrayList<>();
        for (int i = 0; i < 31; i++) {
            tooManyEvents.add(Map.of("articleId", 100L, "eventType", "IMPRESSION"));
        }
        mockMvc.perform(post("/api/user/events/batch")
                        .header("Authorization", "Bearer reader-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("events", tooManyEvents))))
                .andExpect(status().isBadRequest());

        // Valid batch filters to published articles
        mockMvc.perform(post("/api/user/events/batch")
                        .header("Authorization", "Bearer reader-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("events", List.of(
                                Map.of("articleId", 100L, "eventType", "IMPRESSION"),
                                Map.of("articleId", 999L, "eventType", "IMPRESSION")
                        )))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recorded").value(1));

        UserArticleState savedState = new UserArticleState();
        savedState.setUser(reader);
        savedState.setArticle(publishedArticle);
        savedState.setBookmarked(true);
        when(stateRepository.findPublishedBookmarksByUserId(eq(5L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(savedState)));

        mockMvc.perform(get("/api/user/bookmarks")
                        .header("Authorization", "Bearer reader-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].slug").value("ai-agents-2026"));
    }
}
