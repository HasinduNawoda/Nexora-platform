package com.nexora.backend.service;

import com.nexora.backend.DataSeeder;
import com.nexora.backend.entity.NewsItem;
import com.nexora.backend.repository.AdminRepository;
import com.nexora.backend.repository.CategoryRepository;
import com.nexora.backend.repository.NewsItemRepository;
import com.nexora.backend.security.ClientIpUtils;
import com.nexora.backend.security.JwtUtil;
import com.nexora.backend.security.OriginVerifyFilter;
import com.nexora.backend.security.SecurityRoles;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SecurityHardeningServiceTest {

    @Test
    void tokenEncryptionRejectsEmptyOrShortKeyAndRoundTripsValidKey() {
        TokenEncryptionService emptyKeyService = new TokenEncryptionService();
        ReflectionTestUtils.setField(emptyKeyService, "encryptionKey", "");
        assertThrows(IllegalStateException.class, () -> emptyKeyService.encrypt("secret-oauth-token"));

        TokenEncryptionService shortKeyService = new TokenEncryptionService();
        ReflectionTestUtils.setField(shortKeyService, "encryptionKey", "too-short");
        assertThrows(IllegalStateException.class, () -> shortKeyService.encrypt("secret-oauth-token"));

        TokenEncryptionService validService = new TokenEncryptionService();
        ReflectionTestUtils.setField(validService, "encryptionKey", "NexoraStrongAESKey2026!@#");
        String cipher = validService.encrypt("ya29.test-token");
        assertNotNull(cipher);
        assertEquals("ya29.test-token", validService.decrypt(cipher));
    }

    @Test
    void gmailSenderSanitizerDropsQueryInjectionPayloads() {
        List<String> sanitized = GmailService.sanitizeSenders(List.of(
                "@openai.com",
                "digest@techcrunch.com",
                "from:me is:unread",
                "bad) OR (subject:password",
                "invalid space@domain.com"
        ));
        assertEquals(List.of("@openai.com", "digest@techcrunch.com"), sanitized);
    }

    @SuppressWarnings("unchecked")
    @Test
    void newsServiceClampsNegativePageAndOversizedPageSize() {
        NewsItemRepository repo = mock(NewsItemRepository.class);
        when(repo.findAll(any(Specification.class), any(Pageable.class))).thenReturn(Page.empty());

        NewsService newsService = new NewsService(repo);
        newsService.getNewsItems("ai", null, null, null, -5, 50000);

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(repo).findAll(any(Specification.class), pageableCaptor.capture());

        assertEquals(0, pageableCaptor.getValue().getPageNumber());
        assertEquals(100, pageableCaptor.getValue().getPageSize());
    }

    @Test
    void jwtUtilEnforcesMinimumSecretLengthAndEmbedsValidatedRoles() {
        JwtUtil weakJwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(weakJwtUtil, "SECRET", "too-short-secret");
        assertThrows(IllegalStateException.class, () -> weakJwtUtil.generateToken("alice", SecurityRoles.USER));

        JwtUtil validJwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(validJwtUtil, "SECRET", "NexoraStrongJwtSigningSecretKey_Minimum32Bytes!");

        assertThrows(IllegalArgumentException.class, () -> validJwtUtil.generateToken("alice", "SUPERADMIN"));

        String userToken = validJwtUtil.generateToken("alice", SecurityRoles.USER);
        assertTrue(validJwtUtil.isTokenValid(userToken));
        assertEquals("alice", validJwtUtil.extractUsername(userToken));
        assertEquals(SecurityRoles.USER, validJwtUtil.extractRole(userToken));

        String adminToken = validJwtUtil.generateToken("admin", SecurityRoles.ADMIN);
        assertTrue(validJwtUtil.isTokenValid(adminToken));
        assertEquals("admin", validJwtUtil.extractUsername(adminToken));
        assertEquals(SecurityRoles.ADMIN, validJwtUtil.extractRole(adminToken));
    }

    @Test
    void clientIpUtilsRejectsMalformedHeadersAndUsesRightmostForwardedHop() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("198.51.100.10");
        req.addHeader("X-Forwarded-For", "spoofed-garbage, 203.0.113.5, 198.51.100.42");

        assertEquals("198.51.100.10", ClientIpUtils.resolve(req, false));
        assertEquals("198.51.100.42", ClientIpUtils.resolve(req, true));

        MockHttpServletRequest invalidCf = new MockHttpServletRequest();
        invalidCf.setRemoteAddr("198.51.100.10");
        invalidCf.addHeader("CF-Connecting-IP", "1.2.3.4\r\nevil");
        assertEquals("198.51.100.10", ClientIpUtils.resolve(invalidCf, true));
    }

    @Test
    void originVerifyFilterBlocksDirectCallsWhenSecretConfiguredAndAllowsHealth() throws Exception {
        OriginVerifyFilter filter = new OriginVerifyFilter("top-secret-edge-token");

        MockHttpServletRequest directApi = new MockHttpServletRequest("GET", "/api/articles");
        MockHttpServletResponse deniedResp = new MockHttpServletResponse();
        MockFilterChain blockedChain = new MockFilterChain();
        filter.doFilter(directApi, deniedResp, blockedChain);
        assertEquals(403, deniedResp.getStatus());

        MockHttpServletRequest edgeApi = new MockHttpServletRequest("GET", "/api/articles");
        edgeApi.addHeader(OriginVerifyFilter.ORIGIN_VERIFY_HEADER, "top-secret-edge-token");
        MockHttpServletResponse allowedResp = new MockHttpServletResponse();
        MockFilterChain allowedChain = new MockFilterChain();
        filter.doFilter(edgeApi, allowedResp, allowedChain);
        assertEquals(200, allowedResp.getStatus());

        MockHttpServletRequest healthReq = new MockHttpServletRequest("GET", "/actuator/health");
        MockHttpServletResponse healthResp = new MockHttpServletResponse();
        filter.doFilter(healthReq, healthResp, new MockFilterChain());
        assertEquals(200, healthResp.getStatus());
    }

    @Test
    void dataSeederFailsClosedIfInitialAdminPasswordIsBlank() {
        AdminRepository adminRepo = mock(AdminRepository.class);
        CategoryRepository catRepo = mock(CategoryRepository.class);
        when(adminRepo.findByUsername("admin")).thenReturn(Optional.empty());

        DataSeeder seeder = new DataSeeder(adminRepo, catRepo, new BCryptPasswordEncoder());
        ReflectionTestUtils.setField(seeder, "defaultUsername", "admin");
        ReflectionTestUtils.setField(seeder, "defaultPassword", "");

        assertThrows(IllegalStateException.class, () -> seeder.run());
        verify(adminRepo, never()).save(any());
    }
}
