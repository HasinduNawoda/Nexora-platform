package com.nexora.backend.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexora.backend.config.SecurityConfig;
import com.nexora.backend.entity.*;
import com.nexora.backend.exception.GlobalExceptionHandler;
import com.nexora.backend.repository.ReaderUserRepository;
import com.nexora.backend.repository.UserArticleInteractionRepository;
import com.nexora.backend.security.JwtFilter;
import com.nexora.backend.security.JwtUtil;
import com.nexora.backend.security.SecurityRoles;
import com.nexora.backend.security.TokenRevocationService;
import com.nexora.backend.service.CloudinaryService;
import com.nexora.backend.service.UserProfileService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = UserProfileController.class)
@Import({
        SecurityConfig.class,
        JwtFilter.class,
        TokenRevocationService.class,
        GlobalExceptionHandler.class,
        UserProfileService.class
})
class UserProfileControllerSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private JwtUtil jwtUtil;

    @MockitoBean
    private ReaderUserRepository readerUserRepository;

    @MockitoBean
    private UserArticleInteractionRepository interactionRepository;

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
        alice.setPasswordHash("hashed");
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

        byte[] pngHeader = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00};
        MockMultipartFile validPng = new MockMultipartFile(
                "file", "avatar.png", "image/png", pngHeader
        );
        mockMvc.perform(multipart("/api/user/profile/avatar")
                        .file(validPng)
                        .header("Authorization", "Bearer alice-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatarUrl", startsWith("data:image/png;base64,")));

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
}
