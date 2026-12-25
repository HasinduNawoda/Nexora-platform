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
import com.nexora.backend.service.CommentRateLimiter;
import com.nexora.backend.service.CommentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = CommentController.class)
@Import({
        SecurityConfig.class,
        JwtFilter.class,
        TokenRevocationService.class,
        GlobalExceptionHandler.class,
        CommentService.class,
        CommentRateLimiter.class
})
class CommentControllerSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private JwtUtil jwtUtil;

    @MockitoBean
    private ArticleRepository articleRepository;

    @MockitoBean
    private ArticleCommentRepository commentRepository;

    @MockitoBean
    private ReaderUserRepository readerUserRepository;

    @MockitoBean
    private UserArticleInteractionRepository interactionRepository;

    private ReaderUser alice;
    private Article publishedArticle;
    private Article draftArticle;

    @BeforeEach
    void setUp() {
        when(jwtUtil.isTokenValid("alice-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("alice-jwt")).thenReturn("alice");
        when(jwtUtil.extractRole("alice-jwt")).thenReturn(SecurityRoles.USER);

        when(jwtUtil.isTokenValid("bob-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("bob-jwt")).thenReturn("bob");
        when(jwtUtil.extractRole("bob-jwt")).thenReturn(SecurityRoles.USER);

        when(jwtUtil.isTokenValid("spammer-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("spammer-jwt")).thenReturn("spammer");
        when(jwtUtil.extractRole("spammer-jwt")).thenReturn(SecurityRoles.USER);

        when(jwtUtil.isTokenValid("admin-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("admin-jwt")).thenReturn("nexora_admin");
        when(jwtUtil.extractRole("admin-jwt")).thenReturn(SecurityRoles.ADMIN);

        alice = new ReaderUser();
        alice.setId(1L);
        alice.setUsername("alice");
        alice.setUsernameNormalized("alice");
        alice.setPasswordHash("hashed");

        ReaderUser bob = new ReaderUser();
        bob.setId(2L);
        bob.setUsername("bob");
        bob.setUsernameNormalized("bob");
        bob.setPasswordHash("hashed");

        ReaderUser spammer = new ReaderUser();
        spammer.setId(9L);
        spammer.setUsername("spammer");
        spammer.setUsernameNormalized("spammer");
        spammer.setPasswordHash("hashed");

        when(readerUserRepository.findByUsernameNormalized("alice")).thenReturn(Optional.of(alice));
        when(readerUserRepository.findByUsernameNormalized("bob")).thenReturn(Optional.of(bob));
        when(readerUserRepository.findByUsernameNormalized("spammer")).thenReturn(Optional.of(spammer));

        publishedArticle = new Article();
        publishedArticle.setId(10L);
        publishedArticle.setSlug("java-25-virtual-threads");
        publishedArticle.setTitle("Java 25 Virtual Threads");
        publishedArticle.setStatus(ArticleStatus.PUBLISHED);
        publishedArticle.setDate(LocalDate.of(2026, 4, 1));
        publishedArticle.setCommentCount(1L);

        draftArticle = new Article();
        draftArticle.setId(20L);
        draftArticle.setSlug("secret-draft");
        draftArticle.setTitle("Secret Draft");
        draftArticle.setStatus(ArticleStatus.DRAFT);
        draftArticle.setDate(LocalDate.of(2026, 4, 2));
        draftArticle.setCommentCount(0L);
    }

    @Test
    void anonymousCanReadPublishedArticleCommentsAndDraftsAreHidden() throws Exception {
        ArticleComment comment = new ArticleComment();
        comment.setId(5L);
        comment.setArticle(publishedArticle);
        comment.setAuthorUsername("alice");
        comment.setAuthorRole(SecurityRoles.USER);
        comment.setBody("Great breakdown!");
        comment.setCreatedAt(Instant.parse("2026-04-10T10:00:00Z"));

        when(articleRepository.findBySlugAndStatus("java-25-virtual-threads", ArticleStatus.PUBLISHED))
                .thenReturn(Optional.of(publishedArticle));
        when(commentRepository.findByArticleIdAndParentCommentIsNullOrderByCreatedAtDesc(eq(10L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(comment)));

        ArticleComment reply = new ArticleComment();
        reply.setId(6L);
        reply.setArticle(publishedArticle);
        reply.setParentComment(comment);
        reply.setReplyToUsername("alice");
        reply.setAuthorUsername("nexora_admin");
        reply.setAuthorRole(SecurityRoles.ADMIN);
        reply.setBody("Official release is next week.");
        reply.setCreatedAt(Instant.parse("2026-04-10T10:05:00Z"));
        when(commentRepository.findByParentCommentIdInOrderByCreatedAtAsc(eq(List.of(5L)), any(Pageable.class)))
                .thenReturn(List.of(reply));
        when(commentRepository.countByArticleId(10L)).thenReturn(2L);

        mockMvc.perform(get("/api/articles/java-25-virtual-threads/comments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].authorUsername").value("alice"))
                .andExpect(jsonPath("$.items[0].body").value("Great breakdown!"))
                .andExpect(jsonPath("$.items[0].canDelete").value(false))
                .andExpect(jsonPath("$.items[0].replies", hasSize(1)))
                .andExpect(jsonPath("$.items[0].replies[0].authorUsername").value("admin"))
                .andExpect(jsonPath("$.items[0].replies[0].authorRole").value("ADMIN"))
                .andExpect(jsonPath("$.items[0].replies[0].replyToUsername").value("alice"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalComments").value(2));

        when(articleRepository.findBySlugAndStatus("secret-draft", ArticleStatus.PUBLISHED))
                .thenReturn(Optional.empty());

        mockMvc.perform(get("/api/articles/secret-draft/comments"))
                .andExpect(status().isNotFound());
    }

    @Test
    void anonymousCannotPostOrDeleteComments() throws Exception {
        mockMvc.perform(post("/api/articles/java-25-virtual-threads/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("body", "Hello"))))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(delete("/api/articles/java-25-virtual-threads/comments/5"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void readerPostCommentSanitizesControlCharsUpdatesCountAndLogsMlInteraction() throws Exception {
        when(articleRepository.findBySlugAndStatus("java-25-virtual-threads", ArticleStatus.PUBLISHED))
                .thenReturn(Optional.of(publishedArticle));
        when(readerUserRepository.findByUsernameNormalized("alice")).thenReturn(Optional.of(alice));
        when(commentRepository.save(any(ArticleComment.class))).thenAnswer(inv -> {
            ArticleComment c = inv.getArgument(0);
            c.setId(42L);
            c.setCreatedAt(Instant.parse("2026-04-10T11:00:00Z"));
            return c;
        });
        when(commentRepository.countByArticleId(10L)).thenReturn(2L);

        mockMvc.perform(post("/api/articles/java-25-virtual-threads/comments")
                        .header("Authorization", "Bearer alice-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("body", "  Clean\u0000 insight\u0007  "))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.authorUsername").value("alice"))
                .andExpect(jsonPath("$.body").value("Clean insight"))
                .andExpect(jsonPath("$.canDelete").value(true));

        ArgumentCaptor<UserArticleInteraction> interactionCaptor = ArgumentCaptor.forClass(UserArticleInteraction.class);
        verify(interactionRepository).save(interactionCaptor.capture());
        assertEquals(InteractionType.COMMENT, interactionCaptor.getValue().getEventType());
        assertEquals(2L, publishedArticle.getCommentCount());
        verify(articleRepository).updateCommentCount(10L, 2L);
        verify(articleRepository, never()).save(any(Article.class));
    }

    @Test
    void invalidOrOversizedCommentReturnsBadRequestAndRateLimitReturns429() throws Exception {
        mockMvc.perform(post("/api/articles/java-25-virtual-threads/comments")
                        .header("Authorization", "Bearer bob-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("body", "   "))))
                .andExpect(status().isBadRequest());

        String oversized = "a".repeat(1001);
        mockMvc.perform(post("/api/articles/java-25-virtual-threads/comments")
                        .header("Authorization", "Bearer bob-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("body", oversized))))
                .andExpect(status().isBadRequest());

        ReaderUser spammer = new ReaderUser();
        spammer.setId(9L);
        spammer.setUsername("spammer");
        spammer.setUsernameNormalized("spammer");
        spammer.setPasswordHash("hashed");

        when(articleRepository.findBySlugAndStatus("java-25-virtual-threads", ArticleStatus.PUBLISHED))
                .thenReturn(Optional.of(publishedArticle));
        when(readerUserRepository.findByUsernameNormalized("spammer")).thenReturn(Optional.of(spammer));
        when(commentRepository.save(any(ArticleComment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(commentRepository.countByArticleId(10L)).thenReturn(1L);

        for (int i = 0; i < 10; i++) {
            mockMvc.perform(post("/api/articles/java-25-virtual-threads/comments")
                            .header("Authorization", "Bearer spammer-jwt")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("body", "Comment " + i))))
                    .andExpect(status().isCreated());
        }

        mockMvc.perform(post("/api/articles/java-25-virtual-threads/comments")
                        .header("Authorization", "Bearer spammer-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("body", "11th comment"))))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void deleteCommentEnforcesOwnershipAndAllowsAdminModeration() throws Exception {
        ArticleComment alicesComment = new ArticleComment();
        alicesComment.setId(77L);
        alicesComment.setArticle(publishedArticle);
        alicesComment.setAuthorUsername("alice");
        alicesComment.setAuthorRole(SecurityRoles.USER);
        alicesComment.setBody("My comment");

        when(articleRepository.findBySlugAndStatus("java-25-virtual-threads", ArticleStatus.PUBLISHED))
                .thenReturn(Optional.of(publishedArticle));
        when(articleRepository.findBySlug("java-25-virtual-threads"))
                .thenReturn(Optional.of(publishedArticle));
        when(commentRepository.findByIdAndArticleId(77L, 10L))
                .thenReturn(Optional.of(alicesComment));

        // Bob cannot delete Alice's comment
        mockMvc.perform(delete("/api/articles/java-25-virtual-threads/comments/77")
                        .header("Authorization", "Bearer bob-jwt"))
                .andExpect(status().isForbidden());
        verify(commentRepository, never()).delete(any());

        // Alice can delete her own comment
        when(commentRepository.countByArticleId(10L)).thenReturn(0L);
        mockMvc.perform(delete("/api/articles/java-25-virtual-threads/comments/77")
                        .header("Authorization", "Bearer alice-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commentCount").value(0));
        verify(commentRepository).delete(alicesComment);

        // Admin can also delete Alice's comment (which cleans up child replies too)
        mockMvc.perform(delete("/api/articles/java-25-virtual-threads/comments/77")
                        .header("Authorization", "Bearer admin-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commentCount").value(0));
        verify(commentRepository, org.mockito.Mockito.times(2)).deleteByParentCommentId(77L);
    }

    @Test
    void repliesFlattenToRootThreadAndRejectCrossArticleParentIdor() throws Exception {
        ArticleComment root = new ArticleComment();
        root.setId(100L);
        root.setArticle(publishedArticle);
        root.setAuthorUsername("alice");
        root.setAuthorRole(SecurityRoles.USER);
        root.setBody("Root comment");

        ArticleComment nestedReply = new ArticleComment();
        nestedReply.setId(101L);
        nestedReply.setArticle(publishedArticle);
        nestedReply.setParentComment(root);
        nestedReply.setAuthorUsername("bob");
        nestedReply.setAuthorRole(SecurityRoles.USER);
        nestedReply.setBody("Reply from Bob");

        when(articleRepository.findBySlugAndStatus("java-25-virtual-threads", ArticleStatus.PUBLISHED))
                .thenReturn(Optional.of(publishedArticle));
        when(commentRepository.findByIdAndArticleId(101L, 10L)).thenReturn(Optional.of(nestedReply));
        when(commentRepository.findByIdAndArticleId(999L, 10L)).thenReturn(Optional.empty());
        when(commentRepository.save(any(ArticleComment.class))).thenAnswer(inv -> {
            ArticleComment c = inv.getArgument(0);
            c.setId(102L);
            c.setCreatedAt(Instant.parse("2026-04-10T12:00:00Z"));
            return c;
        });
        when(commentRepository.countByArticleId(10L)).thenReturn(3L);

        // Replying to Bob's reply attaches to root (100L) with replyToUsername="bob" and masks admin username as "admin"
        mockMvc.perform(post("/api/articles/java-25-virtual-threads/comments")
                        .header("Authorization", "Bearer admin-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("body", "Thanks Bob!", "parentId", 101))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.parentId").value(100))
                .andExpect(jsonPath("$.authorUsername").value("admin"))
                .andExpect(jsonPath("$.replyToUsername").value("bob"));

        // Cross-article / unknown parentId on this article returns 404
        mockMvc.perform(post("/api/articles/java-25-virtual-threads/comments")
                        .header("Authorization", "Bearer admin-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("body", "Cross article", "parentId", 999))))
                .andExpect(status().isNotFound());
    }
}
