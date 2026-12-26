package com.nexora.backend.service;

import com.nexora.backend.DataSeeder;
import com.nexora.backend.entity.NewsItem;
import com.nexora.backend.repository.AdminRepository;
import com.nexora.backend.repository.CategoryRepository;
import com.nexora.backend.repository.NewsItemRepository;
import com.nexora.backend.security.ClientIpUtils;
import com.nexora.backend.security.JwtUtil;
import com.nexora.backend.security.MediaValidationUtils;
import com.nexora.backend.security.OriginVerifyFilter;
import com.nexora.backend.security.SecurityRoles;
import com.nexora.backend.security.SecurityStateStore;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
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
    void dataSeederFailsClosedIfInitialAdminPasswordIsBlankOrWeak() {
        AdminRepository adminRepo = mock(AdminRepository.class);
        CategoryRepository catRepo = mock(CategoryRepository.class);
        when(adminRepo.findByUsername("admin")).thenReturn(Optional.empty());

        DataSeeder seeder = new DataSeeder(adminRepo, catRepo, new BCryptPasswordEncoder());
        ReflectionTestUtils.setField(seeder, "defaultUsername", "admin");
        ReflectionTestUtils.setField(seeder, "defaultPassword", "");

        assertThrows(IllegalStateException.class, () -> seeder.run());

        ReflectionTestUtils.setField(seeder, "defaultPassword", "weakpass");
        assertThrows(IllegalStateException.class, () -> seeder.run());

        verify(adminRepo, never()).save(any());
    }

    @Test
    void mediaValidationBlocksPixelFloodPngAndTrimsWebpTrailingBytes() throws Exception {
        // Construct a PNG whose IHDR claims 50,000 x 50,000 pixels (would OOM a naive ImageIO.read)
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", baos);
        byte[] realPng = baos.toByteArray();

        byte[] bombPng = realPng.clone();
        // PNG IHDR width is bytes 16..19, height is bytes 20..23 (big-endian)
        bombPng[16] = 0x00; bombPng[17] = 0x00; bombPng[18] = (byte) 0xC3; bombPng[19] = 0x50; // 50000
        bombPng[20] = 0x00; bombPng[21] = 0x00; bombPng[22] = (byte) 0xC3; bombPng[23] = 0x50; // 50000
        assertNull(MediaValidationUtils.sanitizeImageForStorage(bombPng, "image/png"));

        assertNotNull(MediaValidationUtils.sanitizeImageForStorage(realPng, "image/png"));

        // Construct a minimal VP8L WebP (1x1) with trailing junk bytes; sanitizer must trim to exact RIFF size
        byte[] validWebpWithJunk = new byte[36];
        System.arraycopy("RIFF".getBytes(), 0, validWebpWithJunk, 0, 4);
        validWebpWithJunk[4] = 20; // RIFF payload size = 20 -> exact length = 28
        System.arraycopy("WEBP".getBytes(), 0, validWebpWithJunk, 8, 4);
        System.arraycopy("VP8L".getBytes(), 0, validWebpWithJunk, 12, 4);
        validWebpWithJunk[16] = 8; // VP8L chunk size
        validWebpWithJunk[20] = 0x2F; // VP8L signature byte (0x2F) -> width-1=0, height-1=0 (1x1)
        System.arraycopy("<script>".getBytes(), 0, validWebpWithJunk, 28, 8);

        byte[] sanitizedWebp = MediaValidationUtils.sanitizeImageForStorage(validWebpWithJunk, "image/webp");
        assertNotNull(sanitizedWebp);
        assertEquals(28, sanitizedWebp.length);

        // Oversized WebP dimensions (width = 16384 via VP8L 14-bit width-1 = 16383) must be rejected
        byte[] bombWebp = validWebpWithJunk.clone();
        bombWebp[21] = (byte) 0xFF;
        bombWebp[22] = 0x3F; // lower 14 bits = 0x3FFF -> width = 16384 > 4096
        assertNull(MediaValidationUtils.sanitizeImageForStorage(bombWebp, "image/webp"));

        // WebP containing an EXIF chunk with script payload must have metadata chunks stripped
        byte[] exifPayload = "<script>alert(1)</script>".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        int exifChunkBytes = 8 + exifPayload.length + (exifPayload.length & 1);
        byte[] webpWithExif = new byte[28 + exifChunkBytes];
        System.arraycopy(validWebpWithJunk, 0, webpWithExif, 0, 28);
        int totalRiffPayload = 20 + exifChunkBytes;
        webpWithExif[4] = (byte) (totalRiffPayload & 0xFF);
        webpWithExif[5] = (byte) ((totalRiffPayload >>> 8) & 0xFF);
        System.arraycopy("EXIF".getBytes(), 0, webpWithExif, 28, 4);
        webpWithExif[32] = (byte) exifPayload.length;
        System.arraycopy(exifPayload, 0, webpWithExif, 36, exifPayload.length);

        byte[] strippedWebp = MediaValidationUtils.sanitizeImageForStorage(webpWithExif, "image/webp");
        assertNotNull(strippedWebp);
        assertEquals(28, strippedWebp.length);
        assertFalse(new String(strippedWebp, java.nio.charset.StandardCharsets.UTF_8).contains("<script>"));
    }

    @Test
    void chatRateLimiterSkipsPersistentQuotaMutationWhenPerMinuteLimitExceeded() {
        SecurityStateStore stateStore = mock(SecurityStateStore.class);
        when(stateStore.tryIncrementWindow(anyString(), anyLong(), anyInt(), anyLong())).thenReturn(true);
        @SuppressWarnings("unchecked")
        ObjectProvider<SecurityStateStore> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(stateStore);

        ChatRateLimiter limiter = new ChatRateLimiter(provider);
        for (int i = 0; i < ChatRateLimiter.MAX_REQUESTS_PER_IP_PER_MINUTE; i++) {
            limiter.checkAllowed("198.51.100.77");
        }

        // Next call exceeds per-minute cap and must reject WITHOUT hitting persistent hourly/daily DB counters.
        assertThrows(
                com.nexora.backend.exception.RateLimitExceededException.class,
                () -> limiter.checkAllowed("198.51.100.77")
        );
        verify(stateStore, times(ChatRateLimiter.MAX_REQUESTS_PER_IP_PER_MINUTE * 2))
                .tryIncrementWindow(anyString(), anyLong(), anyInt(), anyLong());
    }

    @Test
    void originVerifyFilterFailsClosedWhenRequiredAndSecretBlank() throws Exception {
        OriginVerifyFilter filter = new OriginVerifyFilter("", true);

        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/articles");
        MockHttpServletResponse resp = new MockHttpServletResponse();
        filter.doFilter(req, resp, new MockFilterChain());

        assertEquals(403, resp.getStatus());
    }

    @Test
    @SuppressWarnings("unchecked")
    void securityStateStoreTriggersPeriodicExpiryPurge() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ObjectProvider<JdbcTemplate> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(jdbc);
        when(jdbc.update(startsWith("UPDATE security_kv_state"), any(), any())).thenReturn(1);

        SecurityStateStore store = new SecurityStateStore(provider);
        for (int i = 0; i < 50; i++) {
            store.putExpiry("view:ip|" + i, 999_999L);
        }

        verify(jdbc, times(1)).update(eq("DELETE FROM security_kv_state WHERE expires_at_ms <= ?"), anyLong());

        String oversizedKey = "view:198.51.100.1|" + "a".repeat(300);
        store.putExpiry(oversizedKey, 999_999L);
        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbc, atLeastOnce()).update(startsWith("UPDATE security_kv_state"), any(), keyCaptor.capture());
        assertTrue(keyCaptor.getValue().length() <= 255);
        assertTrue(keyCaptor.getValue().startsWith("h:"));
    }
}
