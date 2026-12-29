package com.nexora.backend.service;

import com.nexora.backend.dto.GmailAuthUrlResponse;
import com.nexora.backend.dto.GmailStatusResponse;
import com.nexora.backend.entity.GmailConnection;
import com.nexora.backend.repository.GmailConnectionRepository;
import com.nexora.backend.repository.NewsItemRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class GmailServiceAuthTest {

    private GmailConnectionRepository connectionRepository;
    private NewsItemRepository newsItemRepository;
    private TokenEncryptionService encryptionService;
    private GmailService gmailService;

    @BeforeEach
    void setUp() {
        connectionRepository = mock(GmailConnectionRepository.class);
        newsItemRepository = mock(NewsItemRepository.class);
        encryptionService = mock(TokenEncryptionService.class);
        gmailService = new GmailService(connectionRepository, newsItemRepository, encryptionService);

        ReflectionTestUtils.setField(gmailService, "clientId", "test-client-id");
        ReflectionTestUtils.setField(gmailService, "clientSecret", "test-client-secret");
        ReflectionTestUtils.setField(gmailService, "redirectUri", "https://nexora.hasindunawoda78.workers.dev/admin/gmail/callback");
    }

    @Test
    void buildAuthUrlLeavesIdNullForNewConnectionAndUsesSingletonLookup() {
        AtomicReference<GmailConnection> persisted = new AtomicReference<>();
        when(connectionRepository.findTopByOrderByIdAsc()).thenReturn(Optional.empty());
        when(connectionRepository.save(any(GmailConnection.class))).thenAnswer(inv -> {
            GmailConnection arg = inv.getArgument(0);
            // Critical invariant: new IDENTITY-generated entities must have null id before save()
            // so Spring Data JPA calls persist() instead of merge() (which throws StaleObjectStateException).
            assertNull(arg.getId(), "New GmailConnection must not assign a manual id before save");
            arg.setId(2L);
            persisted.set(arg);
            return arg;
        });

        GmailAuthUrlResponse response = gmailService.buildAuthUrl("erlang_shen");

        assertNotNull(response.getAuthUrl());
        assertTrue(response.getAuthUrl().startsWith("https://accounts.google.com/o/oauth2/v2/auth?"));
        assertTrue(response.getAuthUrl().contains("gmail.send"));
        assertNotNull(persisted.get());
        assertTrue(persisted.get().getOauthState().startsWith("erlang_shen:"));
        assertNotNull(persisted.get().getOauthStateCreatedAt());
    }

    @Test
    void statusAndConnectedWorkWhenDatabaseAssignsNonOneGeneratedId() {
        GmailConnection rowWithId2 = new GmailConnection();
        rowWithId2.setId(2L);
        rowWithId2.setEmail("hasindu.nexora@gmail.com");
        rowWithId2.setEncryptedRefreshToken("v2:encrypted");
        when(connectionRepository.findTopByOrderByIdAsc()).thenReturn(Optional.of(rowWithId2));

        GmailStatusResponse status = gmailService.getStatus();
        assertTrue(status.isConnected());
        assertEquals("hasindu.nexora@gmail.com", status.getEmail());
        assertTrue(gmailService.isConnected());
    }

    @Test
    void buildAuthUrlFailsClearlyWhenOAuthCredentialsMissing() {
        ReflectionTestUtils.setField(gmailService, "clientId", "");

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> gmailService.buildAuthUrl("admin")
        );
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
    }

    @Test
    void getNewsEmailsReturnsClearDisconnectedMessageWhenNotConnected() {
        when(connectionRepository.findTopByOrderByIdAsc()).thenReturn(Optional.empty());

        List<Map<String, String>> result = gmailService.getNewsEmails(List.of("@openai.com"));
        assertEquals(1, result.size());
        assertEquals("Gmail is not connected — please connect first", result.get(0).get("error"));
    }
}
