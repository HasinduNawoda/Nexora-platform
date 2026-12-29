package com.nexora.backend.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexora.backend.config.SecurityConfig;
import com.nexora.backend.dto.GmailStatusResponse;
import com.nexora.backend.entity.Admin;
import com.nexora.backend.entity.Article;
import com.nexora.backend.entity.ArticleStatus;
import com.nexora.backend.entity.NewsletterCampaign;
import com.nexora.backend.entity.NewsletterSentArticle;
import com.nexora.backend.entity.NewsletterSettings;
import com.nexora.backend.entity.NewsletterSubscriber;
import com.nexora.backend.entity.ReaderUser;
import com.nexora.backend.exception.GlobalExceptionHandler;
import com.nexora.backend.repository.AdminRepository;
import com.nexora.backend.repository.ArticleRepository;
import com.nexora.backend.repository.NewsletterCampaignRepository;
import com.nexora.backend.repository.NewsletterSentArticleRepository;
import com.nexora.backend.repository.NewsletterSettingsRepository;
import com.nexora.backend.repository.NewsletterSubscriberRepository;
import com.nexora.backend.repository.ReaderUserRepository;
import com.nexora.backend.repository.UserPreferenceRepository;
import com.nexora.backend.security.JwtFilter;
import com.nexora.backend.security.JwtUtil;
import com.nexora.backend.security.SecurityRoles;
import com.nexora.backend.security.TokenRevocationService;
import com.nexora.backend.service.GmailService;
import com.nexora.backend.service.LoginSecurityService;
import com.nexora.backend.service.NewsletterEmailBuilder;
import com.nexora.backend.service.NewsletterRateLimiter;
import com.nexora.backend.service.NewsletterService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = {NewsletterController.class, AuthController.class})
@Import({
        SecurityConfig.class,
        JwtFilter.class,
        TokenRevocationService.class,
        GlobalExceptionHandler.class,
        LoginSecurityService.class,
        NewsletterRateLimiter.class,
        NewsletterEmailBuilder.class,
        NewsletterService.class
})
@TestPropertySource(properties = {
        "chat.trust-proxy-headers=false",
        "newsletter.site-base-url=https://nexora.hasindunawoda78.workers.dev"
})
class NewsletterSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private LoginSecurityService loginSecurityService;

    @Autowired
    private NewsletterService newsletterService;

    @Autowired
    private NewsletterEmailBuilder emailBuilder;

    @MockitoBean
    private NewsletterSubscriberRepository subscriberRepository;

    @MockitoBean
    private NewsletterSettingsRepository settingsRepository;

    @MockitoBean
    private NewsletterCampaignRepository campaignRepository;

    @MockitoBean
    private NewsletterSentArticleRepository sentArticleRepository;

    @MockitoBean
    private ArticleRepository articleRepository;

    @MockitoBean
    private AdminRepository adminRepository;

    @MockitoBean
    private ReaderUserRepository readerUserRepository;

    @MockitoBean
    private UserPreferenceRepository userPreferenceRepository;

    @MockitoBean
    private GmailService gmailService;

    @MockitoBean
    private JwtUtil jwtUtil;

    private final Map<String, NewsletterSubscriber> subStore = new ConcurrentHashMap<>();
    private final AtomicLong subSeq = new AtomicLong(1);
    private Article leadPublished;
    private Article secondPublished;
    private Article secretDraft;

    @BeforeEach
    void setUp() {
        subStore.clear();
        Admin admin = new Admin();
        admin.setId(1L);
        admin.setUsername("nexora_admin");
        admin.setPasswordHash("hashed");
        when(adminRepository.findByUsername("nexora_admin")).thenReturn(Optional.of(admin));

        ReaderUser readerAlice = new ReaderUser();
        readerAlice.setId(2L);
        readerAlice.setUsername("reader_alice");
        readerAlice.setUsernameNormalized("reader_alice");
        readerAlice.setPasswordHash("hashed");
        when(readerUserRepository.findByUsernameNormalized("reader_alice")).thenReturn(Optional.of(readerAlice));

        when(jwtUtil.isTokenValid("admin-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("admin-jwt")).thenReturn("nexora_admin");
        when(jwtUtil.extractRole("admin-jwt")).thenReturn(SecurityRoles.ADMIN);

        when(jwtUtil.isTokenValid("user-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("user-jwt")).thenReturn("reader_alice");
        when(jwtUtil.extractRole("user-jwt")).thenReturn(SecurityRoles.USER);

        when(subscriberRepository.findByEmailNormalized(anyString())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            return Optional.ofNullable(subStore.get(key));
        });
        when(subscriberRepository.findByUnsubscribeToken(anyString())).thenAnswer(inv -> {
            String tok = inv.getArgument(0);
            return subStore.values().stream()
                    .filter(s -> tok.equals(s.getUnsubscribeToken()))
                    .findFirst();
        });
        when(subscriberRepository.save(any(NewsletterSubscriber.class))).thenAnswer(inv -> {
            NewsletterSubscriber s = inv.getArgument(0);
            if (s.getId() == null) {
                s.setId(subSeq.getAndIncrement());
            }
            subStore.put(s.getEmailNormalized(), s);
            return s;
        });
        when(subscriberRepository.findBySubscribedTrue()).thenAnswer(inv ->
                subStore.values().stream().filter(NewsletterSubscriber::isSubscribed).toList());
        when(subscriberRepository.countBySubscribedTrue()).thenAnswer(inv ->
                subStore.values().stream().filter(NewsletterSubscriber::isSubscribed).count());

        leadPublished = new Article();
        leadPublished.setId(20L);
        leadPublished.setTitle("Best Story <script>alert(1)</script>");
        leadPublished.setSlug("best-story");
        leadPublished.setExcerpt("Lead excerpt summary");
        leadPublished.setImagePath("https://res.cloudinary.com/demo/image/upload/lead.png");
        leadPublished.setDate(LocalDate.now());
        leadPublished.setStatus(ArticleStatus.PUBLISHED);

        secondPublished = new Article();
        secondPublished.setId(19L);
        secondPublished.setTitle("Earlier Story");
        secondPublished.setSlug("earlier-story");
        secondPublished.setExcerpt("Second excerpt");
        secondPublished.setImagePath("javascript:alert(2)");
        secondPublished.setDate(LocalDate.now());
        secondPublished.setStatus(ArticleStatus.PUBLISHED);

        secretDraft = new Article();
        secretDraft.setId(21L);
        secretDraft.setTitle("Secret Draft Story");
        secretDraft.setSlug("secret-draft");
        secretDraft.setExcerpt("Unreleased content");
        secretDraft.setDate(LocalDate.now());
        secretDraft.setStatus(ArticleStatus.DRAFT);

        when(articleRepository.findByIdInAndStatus(anyCollection(), eq(ArticleStatus.PUBLISHED)))
                .thenReturn(List.of(leadPublished, secondPublished));
        when(articleRepository.findByStatusAndDateGreaterThanEqualOrderByDateDescIdDesc(
                eq(ArticleStatus.PUBLISHED), any(LocalDate.class)))
                .thenReturn(List.of(leadPublished, secondPublished));
        when(articleRepository.findTop20ByStatusOrderByDateDescIdDesc(ArticleStatus.PUBLISHED))
                .thenReturn(List.of(leadPublished, secondPublished));
        when(sentArticleRepository.findAllSentArticleIds()).thenReturn(List.of());
        when(gmailService.getStatus()).thenReturn(new GmailStatusResponse(true, "sender@gmail.com", null));
        when(gmailService.isConnected()).thenReturn(true);
    }

    @Test
    void publicSubscribeIsDuplicateSafeAndGuestRegistrationLinksWithoutDuplicateError() throws Exception {
        // 1. Anonymous visitor follows with email
        mockMvc.perform(post("/api/newsletter/subscribe")
                        .with(req -> { req.setRemoteAddr("198.51.100.31"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", "Alice@Example.com"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message", containsString("subscribed")));

        // 2. Following again with same email in different case reuses single row (no duplicate error)
        mockMvc.perform(post("/api/newsletter/subscribe")
                        .with(req -> { req.setRemoteAddr("198.51.100.31"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", "alice@example.com"))))
                .andExpect(status().isOk());

        assertEquals(1, subStore.size());
        assertNull(subStore.get("alice@example.com").getReaderUser());
        assertTrue(subStore.get("alice@example.com").isSubscribed());

        // 3. Same user later registers with that email & chooses updates=false -> links readerUser & unsubscribes cleanly
        when(readerUserRepository.existsByUsernameNormalized("alice_reader")).thenReturn(false);
        when(readerUserRepository.findByEmailIgnoreCase("alice@example.com")).thenReturn(Optional.empty());
        when(readerUserRepository.save(any(ReaderUser.class))).thenAnswer(inv -> {
            ReaderUser u = inv.getArgument(0);
            u.setId(55L);
            return u;
        });
        when(jwtUtil.generateToken("alice_reader", SecurityRoles.USER)).thenReturn("alice-jwt");

        mockMvc.perform(post("/api/auth/register")
                        .with(req -> { req.setRemoteAddr("198.51.100.32"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "alice_reader",
                                "email", "alice@example.com",
                                "password", "StrongReader#2026",
                                "newsletterOptIn", false
                        ))))
                .andExpect(status().isCreated());

        assertEquals(1, subStore.size());
        assertNotNull(subStore.get("alice@example.com").getReaderUser());
        assertEquals(55L, subStore.get("alice@example.com").getReaderUser().getId());
        assertFalse(subStore.get("alice@example.com").isSubscribed());

        // 4. Registering with newsletterOptIn=true but no email is rejected with 400
        mockMvc.perform(post("/api/auth/register")
                        .with(req -> { req.setRemoteAddr("198.51.100.33"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "bob_reader",
                                "password", "StrongReader#2026",
                                "newsletterOptIn", true
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("Email")));
    }

    @Test
    void honeypotAndRateLimiterProtectPublicNewsletterSubscribe() throws Exception {
        // Honeypot filled -> 400 + IP quarantined -> subsequent requests return 429
        mockMvc.perform(post("/api/newsletter/subscribe")
                        .with(req -> { req.setRemoteAddr("198.51.100.41"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "bot@spam.invalid",
                                "website", "https://spam.invalid"
                        ))))
                .andExpect(status().isBadRequest());

        assertTrue(loginSecurityService.isQuarantined("198.51.100.41"));

        mockMvc.perform(post("/api/newsletter/subscribe")
                        .with(req -> { req.setRemoteAddr("198.51.100.41"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", "clean@example.com"))))
                .andExpect(status().isTooManyRequests());

        // Per-IP rate limit blocks >5 calls per minute
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/newsletter/subscribe")
                            .with(req -> { req.setRemoteAddr("198.51.100.42"); return req; })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("email", "u" + i + "@example.com"))))
                    .andExpect(status().isOk());
        }
        mockMvc.perform(post("/api/newsletter/subscribe")
                        .with(req -> { req.setRemoteAddr("198.51.100.42"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", "u6@example.com"))))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void adminNewsletterEndpointsEnforceRbacAndFilterDraftsAndEscapeHtml() throws Exception {
        mockMvc.perform(get("/api/admin/newsletter"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/admin/newsletter")
                        .header("Authorization", "Bearer user-jwt"))
                .andExpect(status().isForbidden());

        NewsletterSettings settings = new NewsletterSettings();
        settings.setId(NewsletterSettings.SINGLE_ROW_ID);
        settings.setAutoBaselineDate(LocalDate.now());
        when(settingsRepository.findById(NewsletterSettings.SINGLE_ROW_ID)).thenReturn(Optional.of(settings));
        when(campaignRepository.findTop20ByOrderBySentAtDesc()).thenReturn(List.of());

        mockMvc.perform(get("/api/admin/newsletter")
                        .header("Authorization", "Bearer admin-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.queuedArticles[0].id").value(20))
                .andExpect(jsonPath("$.gmailConnected").value(true));

        // Admin subscribers list endpoint is protected & returns paginated followers
        mockMvc.perform(get("/api/admin/newsletter/subscribers")
                        .header("Authorization", "Bearer user-jwt"))
                .andExpect(status().isForbidden());
        when(subscriberRepository.findAll(any(org.springframework.data.domain.Pageable.class)))
                .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of()));
        mockMvc.perform(get("/api/admin/newsletter/subscribers")
                        .header("Authorization", "Bearer admin-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());

        // Preview escapes script tags, strips javascript: thumbnails, and omits DRAFT IDs (21)
        mockMvc.perform(post("/api/admin/newsletter/preview")
                        .header("Authorization", "Bearer admin-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "articleIds", List.of(20L, 21L, 19L),
                                "leadSummary", "Special <img src=x onerror=alert(9)> lead note",
                                "subject", "Daily Update"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.htmlBody", not(containsString("<script>"))))
                .andExpect(jsonPath("$.htmlBody", not(containsString("javascript:"))))
                .andExpect(jsonPath("$.htmlBody", not(containsString("<img src=x onerror"))))
                .andExpect(jsonPath("$.htmlBody", not(containsString("Secret Draft Story"))))
                .andExpect(jsonPath("$.htmlBody", containsString("Editor's Quick Summary")));
    }

    @Test
    void unsubscribeTokenWorksAndAutoSchedulerUsesLeadExcerpt() throws Exception {
        mockMvc.perform(post("/api/newsletter/subscribe")
                        .with(req -> { req.setRemoteAddr("198.51.100.51"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", "reader@example.com"))))
                .andExpect(status().isOk());

        String token = subStore.get("reader@example.com").getUnsubscribeToken();
        assertNotNull(token);

        // Auto scheduler triggers when autoSendEnabled=true and target time <= now
        ZonedDateTime nowColombo = ZonedDateTime.now(ZoneId.of("Asia/Colombo"));
        NewsletterSettings autoSettings = new NewsletterSettings();
        autoSettings.setId(NewsletterSettings.SINGLE_ROW_ID);
        autoSettings.setAutoSendEnabled(true);
        autoSettings.setAutoSendHour(nowColombo.getHour());
        autoSettings.setAutoSendMinute(0);
        autoSettings.setAutoSendTimezone("Asia/Colombo");
        autoSettings.setAutoBaselineDate(LocalDate.now().minusDays(1));
        when(settingsRepository.findById(NewsletterSettings.SINGLE_ROW_ID)).thenReturn(Optional.of(autoSettings));
        when(settingsRepository.save(any(NewsletterSettings.class))).thenAnswer(inv -> inv.getArgument(0));
        when(campaignRepository.save(any(NewsletterCampaign.class))).thenAnswer(inv -> {
            NewsletterCampaign c = inv.getArgument(0);
            if (c.getId() == null) c.setId(100L);
            return c;
        });
        when(sentArticleRepository.existsByArticleId(any())).thenReturn(false);

        newsletterService.runAutomatedDailyDigestIfDue();

        verify(campaignRepository, atLeastOnce()).save(argThat(c ->
                "AUTO".equals(c.getMode()) && "Lead excerpt summary".equals(c.getLeadSummary())));

        // Unsubscribe disables delivery
        mockMvc.perform(post("/api/newsletter/unsubscribe")
                        .with(req -> { req.setRemoteAddr("198.51.100.52"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", token))))
                .andExpect(status().isOk());
        assertFalse(subStore.get("reader@example.com").isSubscribed());

        // Email builder always includes personal unsubscribe link
        var rendered = emailBuilder.build("Test", List.of(leadPublished), null, token);
        assertTrue(rendered.htmlBody().contains("/unsubscribe?token=" + token));
    }
}
