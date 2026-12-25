package com.nexora.backend.controller;

import com.nexora.backend.config.SecurityConfig;
import com.nexora.backend.entity.Article;
import com.nexora.backend.entity.ArticleStatus;
import com.nexora.backend.entity.Category;
import com.nexora.backend.entity.MediaFormat;
import com.nexora.backend.entity.ReaderUser;
import com.nexora.backend.entity.ReadingDepth;
import com.nexora.backend.entity.TechnicalLevel;
import com.nexora.backend.entity.UserPreference;
import com.nexora.backend.exception.GlobalExceptionHandler;
import com.nexora.backend.repository.ArticleMlRepository;
import com.nexora.backend.repository.ArticleRepository;
import com.nexora.backend.repository.ReaderUserRepository;
import com.nexora.backend.repository.UserArticleInteractionRepository;
import com.nexora.backend.repository.UserArticleStateRepository;
import com.nexora.backend.repository.UserPreferenceRepository;
import com.nexora.backend.security.JwtFilter;
import com.nexora.backend.security.JwtUtil;
import com.nexora.backend.security.SecurityRoles;
import com.nexora.backend.security.TokenRevocationService;
import com.nexora.backend.service.ArticleIndexingService;
import com.nexora.backend.service.MlServiceClient;
import com.nexora.backend.service.RecommendationRateLimiter;
import com.nexora.backend.service.RecommendationService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = RecommendationController.class)
@Import({
        SecurityConfig.class,
        JwtFilter.class,
        TokenRevocationService.class,
        GlobalExceptionHandler.class,
        MlServiceClient.class,
        ArticleIndexingService.class,
        RecommendationRateLimiter.class,
        RecommendationService.class
})
class RecommendationSecurityIntegrationTest {

    private static HttpServer mockMlServer;
    private static final AtomicInteger mockMlStatus = new AtomicInteger(200);
    private static final AtomicReference<String> lastInternalToken = new AtomicReference<>("");
    private static final AtomicReference<String> nextMlRecommendJson = new AtomicReference<>("");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtUtil jwtUtil;

    @MockitoBean
    private ReaderUserRepository readerUserRepository;

    @MockitoBean
    private UserPreferenceRepository preferenceRepository;

    @MockitoBean
    private UserArticleInteractionRepository interactionRepository;

    @MockitoBean
    private UserArticleStateRepository stateRepository;

    @MockitoBean
    private ArticleRepository articleRepository;

    @MockitoBean
    private ArticleMlRepository articleMlRepository;

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) throws IOException {
        if (mockMlServer == null) {
            mockMlServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            mockMlServer.createContext("/internal/embed-query", exchange -> {
                lastInternalToken.set(exchange.getRequestHeaders().getFirst("X-Internal-Token"));
                String body = "{\"embedding\":[" + "0.01,".repeat(383) + "0.01],\"model_name\":\"mock-384\"}";
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(mockMlStatus.get(), bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }
            });
            mockMlServer.createContext("/internal/recommend", exchange -> {
                lastInternalToken.set(exchange.getRequestHeaders().getFirst("X-Internal-Token"));
                byte[] bytes = nextMlRecommendJson.get().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(mockMlStatus.get(), bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }
            });
            mockMlServer.start();
        }
        int port = mockMlServer.getAddress().getPort();
        registry.add("ml.service.enabled", () -> "true");
        registry.add("ml.service.url", () -> "http://127.0.0.1:" + port);
        registry.add("ml.service.internal-token", () -> "test-internal-secret");
    }

    @AfterAll
    static void stopServer() {
        if (mockMlServer != null) {
            mockMlServer.stop(0);
            mockMlServer = null;
        }
    }

    @BeforeEach
    void setUp() {
        mockMlStatus.set(200);
        lastInternalToken.set("");

        when(jwtUtil.isTokenValid("reader-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("reader-jwt")).thenReturn("alice");
        when(jwtUtil.extractRole("reader-jwt")).thenReturn(SecurityRoles.USER);

        when(jwtUtil.isTokenValid("admin-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("admin-jwt")).thenReturn("nexora_admin");
        when(jwtUtil.extractRole("admin-jwt")).thenReturn(SecurityRoles.ADMIN);

        ReaderUser reader = new ReaderUser();
        reader.setId(5L);
        reader.setUsername("alice");
        reader.setUsernameNormalized("alice");
        when(readerUserRepository.findByUsernameNormalized("alice")).thenReturn(Optional.of(reader));

        Category aiCat = new Category();
        aiCat.setId(1L);
        aiCat.setName("AI");

        Category hwCat = new Category();
        hwCat.setId(2L);
        hwCat.setName("Hardware");

        UserPreference pref = new UserPreference();
        pref.setUser(reader);
        pref.setPreferredCategories(List.of(aiCat));
        pref.setPreferredDepth(ReadingDepth.DEEP_DIVE);
        pref.setPreferredTechLevel(TechnicalLevel.PRACTITIONER);
        pref.setPreferredMediaFormat(MediaFormat.TEXT_FOCUSED);
        pref.setOnboardingCompleted(true);
        when(preferenceRepository.findByUserId(5L)).thenReturn(Optional.of(pref));

        Article aiArticle = new Article();
        aiArticle.setId(101L);
        aiArticle.setSlug("pgvector-hybrid-rag");
        aiArticle.setTitle("Hybrid RAG with pgvector");
        aiArticle.setExcerpt("Deep dive into semantic retrieval");
        aiArticle.setDate(LocalDate.now());
        aiArticle.setReadTime("9 min");
        aiArticle.setViews(250L);
        aiArticle.setStatus(ArticleStatus.PUBLISHED);
        aiArticle.setCategories(List.of(aiCat));

        Article hwArticle = new Article();
        hwArticle.setId(102L);
        hwArticle.setSlug("new-arm-chips");
        hwArticle.setTitle("Next-Gen ARM Chips");
        hwArticle.setExcerpt("Short hardware brief");
        hwArticle.setDate(LocalDate.now().minusDays(2));
        hwArticle.setReadTime("2 min");
        hwArticle.setViews(40L);
        hwArticle.setStatus(ArticleStatus.PUBLISHED);
        hwArticle.setCategories(List.of(hwCat));

        when(stateRepository.findExcludedArticleIdsByUserId(5L)).thenReturn(List.of());
        when(interactionRepository.findTop100ByUserIdOrderByCreatedAtDesc(5L)).thenReturn(List.of());
        when(articleMlRepository.findProfilesByArticleIds(anyCollection())).thenReturn(Map.of());
        when(articleMlRepository.findTopSimilarPublishedArticleIds(any(), any(), eq(40))).thenReturn(List.of());
        when(articleRepository.findRecentByStatusWithCategories(eq(ArticleStatus.PUBLISHED), any(Pageable.class)))
                .thenReturn(List.of(hwArticle, aiArticle));
        when(articleRepository.findByStatus(ArticleStatus.PUBLISHED)).thenReturn(List.of());

        nextMlRecommendJson.set("""
                {
                  "items": [
                    {
                      "article_id": 101,
                      "score": 0.91,
                      "reasons": ["Matches your interest in AI", "Fits your deep dive depth"],
                      "feature_breakdown": {"semantic": 0.88}
                    },
                    {
                      "article_id": 102,
                      "score": 0.42,
                      "reasons": ["Fresh story in Nexora"],
                      "feature_breakdown": {"semantic": 0.31}
                    }
                  ],
                  "user_vector": null,
                  "model_version": "hybrid-mmr-v1"
                }
                """);
    }

    @Test
    void enforcesRbacBetweenReaderRecommendationsAndAdminReindex() throws Exception {
        mockMvc.perform(get("/api/recommendations"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/recommendations")
                        .header("Authorization", "Bearer admin-jwt"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/admin/recommendations/reindex")
                        .header("Authorization", "Bearer reader-jwt"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/admin/recommendations/reindex")
                        .header("Authorization", "Bearer admin-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.indexed").value(0));
    }

    @Test
    void callsPythonMlServiceWithInternalTokenAndReturnsRankedRecommendations() throws Exception {
        mockMvc.perform(get("/api/recommendations").param("limit", "10")
                        .header("Authorization", "Bearer reader-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modelVersion").value("hybrid-mmr-v1"))
                .andExpect(jsonPath("$.fallbackUsed").value(false))
                .andExpect(jsonPath("$.onboardingCompleted").value(true))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].id").value(101))
                .andExpect(jsonPath("$.items[0].reasons[0]").value("Matches your interest in AI"));

        assertEquals("test-internal-secret", lastInternalToken.get());
    }

    @Test
    void fallsBackGracefullyToJavaRankerWhenMlServiceFails() throws Exception {
        mockMlStatus.set(503);

        mockMvc.perform(get("/api/recommendations")
                        .header("Authorization", "Bearer reader-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modelVersion").value("java-fallback-v1"))
                .andExpect(jsonPath("$.fallbackUsed").value(true))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].id").value(101));
    }

    @Test
    void rateLimitsExcessiveRecommendationRequestsPerUser() throws Exception {
        ReaderUser floodBob = new ReaderUser();
        floodBob.setId(99L);
        floodBob.setUsername("flood_bob");
        floodBob.setUsernameNormalized("flood_bob");
        when(readerUserRepository.findByUsernameNormalized("flood_bob")).thenReturn(Optional.of(floodBob));
        when(preferenceRepository.findByUserId(99L)).thenReturn(Optional.empty());
        when(stateRepository.findExcludedArticleIdsByUserId(99L)).thenReturn(List.of());
        when(interactionRepository.findTop100ByUserIdOrderByCreatedAtDesc(99L)).thenReturn(List.of());

        when(jwtUtil.isTokenValid("flood-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("flood-jwt")).thenReturn("flood_bob");
        when(jwtUtil.extractRole("flood-jwt")).thenReturn(SecurityRoles.USER);

        for (int i = 0; i < RecommendationRateLimiter.MAX_REQUESTS_PER_USER_PER_MINUTE; i++) {
            mockMvc.perform(get("/api/recommendations")
                            .header("Authorization", "Bearer flood-jwt"))
                    .andExpect(status().isOk());
        }

        mockMvc.perform(get("/api/recommendations")
                        .header("Authorization", "Bearer flood-jwt"))
                .andExpect(status().isTooManyRequests());
    }
}
