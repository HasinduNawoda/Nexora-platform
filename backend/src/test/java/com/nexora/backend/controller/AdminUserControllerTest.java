package com.nexora.backend.controller;

import com.nexora.backend.config.SecurityConfig;
import com.nexora.backend.entity.NewsletterSubscriber;
import com.nexora.backend.entity.ReaderUser;
import com.nexora.backend.exception.GlobalExceptionHandler;
import com.nexora.backend.repository.NewsletterSubscriberRepository;
import com.nexora.backend.repository.ReaderUserRepository;
import com.nexora.backend.security.JwtFilter;
import com.nexora.backend.security.JwtUtil;
import com.nexora.backend.security.SecurityRoles;
import com.nexora.backend.security.TokenRevocationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AdminUserController.class)
@Import({
        SecurityConfig.class,
        JwtFilter.class,
        TokenRevocationService.class,
        GlobalExceptionHandler.class
})
class AdminUserControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtUtil jwtUtil;

    @MockitoBean
    private ReaderUserRepository readerUserRepository;

    @MockitoBean
    private NewsletterSubscriberRepository subscriberRepository;

    private ReaderUser alice;
    private ReaderUser bob;

    @BeforeEach
    void setUp() {
        when(jwtUtil.isTokenValid("user-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("user-jwt")).thenReturn("alice");
        when(jwtUtil.extractRole("user-jwt")).thenReturn(SecurityRoles.USER);

        when(jwtUtil.isTokenValid("admin-jwt")).thenReturn(true);
        when(jwtUtil.extractUsername("admin-jwt")).thenReturn("nexora_admin");
        when(jwtUtil.extractRole("admin-jwt")).thenReturn(SecurityRoles.ADMIN);

        alice = new ReaderUser();
        alice.setId(1L);
        alice.setUsername("alice");
        alice.setUsernameNormalized("alice");
        alice.setEmail("alice@nexora.dev");
        alice.setPasswordHash("hashed-secret");
        alice.setCreatedAt(Instant.parse("2026-04-01T10:00:00Z"));
        alice.setLastLoginAt(Instant.parse("2026-04-10T12:30:00Z"));

        bob = new ReaderUser();
        bob.setId(2L);
        bob.setUsername("bob");
        bob.setUsernameNormalized("bob");
        bob.setEmail(null);
        bob.setAvatarUrl("data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAAB");
        bob.setPasswordHash("another-secret");
        bob.setCreatedAt(Instant.parse("2026-04-02T08:00:00Z"));

        alice.setAvatarUrl("https://res.cloudinary.com/demo/image/upload/alice.png");

        when(readerUserRepository.findByUsernameNormalized("alice")).thenReturn(Optional.of(alice));
    }

    @Test
    void listUsersRequiresAdminRole() throws Exception {
        mockMvc.perform(get("/api/admin/users"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/admin/users")
                        .header("Authorization", "Bearer user-jwt"))
                .andExpect(status().isForbidden());
    }

    @Test
    void listUsersReturnsPaginatedSafeUserSummariesForAdmin() throws Exception {
        when(readerUserRepository.findAll(any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(bob, alice)));
        NewsletterSubscriber aliceSub = new NewsletterSubscriber();
        aliceSub.setReaderUser(alice);
        aliceSub.setEmail("alice@nexora.dev");
        aliceSub.setEmailNormalized("alice@nexora.dev");
        aliceSub.setSubscribed(true);
        when(subscriberRepository.findByReaderUserIdInAndSubscribedTrue(any()))
                .thenReturn(List.of(aliceSub));
        when(subscriberRepository.findByEmailNormalizedInAndSubscribedTrue(any()))
                .thenReturn(List.of(aliceSub));

        mockMvc.perform(get("/api/admin/users")
                        .header("Authorization", "Bearer admin-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.items[0].username").value("bob"))
                .andExpect(jsonPath("$.items[0].avatarUrl").doesNotExist())
                .andExpect(jsonPath("$.items[0].followed").value(false))
                .andExpect(jsonPath("$.items[1].username").value("alice"))
                .andExpect(jsonPath("$.items[1].avatarUrl").value("https://res.cloudinary.com/demo/image/upload/alice.png"))
                .andExpect(jsonPath("$.items[1].email").value("alice@nexora.dev"))
                .andExpect(jsonPath("$.items[1].followed").value(true))
                .andExpect(jsonPath("$.items[1].createdAt").value("2026-04-01T10:00:00Z"))
                .andExpect(jsonPath("$.items[1].lastLoginAt").value("2026-04-10T12:30:00Z"))
                .andExpect(jsonPath("$.items[1].passwordHash").doesNotExist())
                .andExpect(jsonPath("$.items[1].tokenVersion").doesNotExist());
    }

    @Test
    void listUsersFiltersByQuery() throws Exception {
        when(readerUserRepository.findByUsernameContainingIgnoreCaseOrEmailContainingIgnoreCase(
                eq("alice"), eq("alice"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(alice)));

        mockMvc.perform(get("/api/admin/users")
                        .param("q", " alice ")
                        .header("Authorization", "Bearer admin-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].username").value("alice"));

        verify(readerUserRepository).findByUsernameContainingIgnoreCaseOrEmailContainingIgnoreCase(
                eq("alice"), eq("alice"), any(Pageable.class));
    }
}
