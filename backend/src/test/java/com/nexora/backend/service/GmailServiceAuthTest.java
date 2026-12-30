package com.nexora.backend.service;

import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.MessagePart;
import com.google.api.services.gmail.model.MessagePartBody;
import com.google.api.services.gmail.model.MessagePartHeader;
import com.nexora.backend.dto.GmailAuthUrlResponse;
import com.nexora.backend.dto.GmailStatusResponse;
import com.nexora.backend.entity.GmailConnection;
import com.nexora.backend.entity.NewsItem;
import com.nexora.backend.repository.GmailConnectionRepository;
import com.nexora.backend.repository.NewsItemRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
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

    @Test
    void parseMessageHandlesLongSourceUrlAndNulBytesWithoutCrashing() {
        String longTrackingUrl = "https://accounts.google.com/AccountChooser?continue=" + "a".repeat(450);
        String html = "<p>Security\u0000 alert</p><a href=\"" + longTrackingUrl + "\">Review</a>";
        String encodedHtml = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(html.getBytes(StandardCharsets.UTF_8));

        MessagePart htmlPart = new MessagePart()
                .setMimeType("text/html")
                .setBody(new MessagePartBody().setData(encodedHtml));

        MessagePart root = new MessagePart()
                .setMimeType("multipart/alternative")
                .setHeaders(List.of(
                        new MessagePartHeader().setName("Subject").setValue("Security\u0000 alert"),
                        new MessagePartHeader().setName("From").setValue("Google <no-reply@accounts.google.com>")
                ))
                .setParts(List.of(htmlPart));

        Message msg = new Message().setId("msg-1").setInternalDate(1700000000000L).setPayload(root);

        NewsItem item = gmailService.parseMessage(msg);
        assertNotNull(item);
        assertEquals("Security alert", item.getTitle());
        assertEquals("Google", item.getSource());
        assertEquals(longTrackingUrl, item.getSourceUrl());
        assertFalse(item.getPreview().contains("\u0000"));
    }

    @Test
    void parseMessageIgnoresMalformedBase64BodyPart() {
        MessagePart badPart = new MessagePart()
                .setMimeType("text/plain")
                .setBody(new MessagePartBody().setData("not!valid*base64$$$"));
        MessagePart root = new MessagePart()
                .setMimeType("multipart/alternative")
                .setHeaders(List.of(
                        new MessagePartHeader().setName("Subject").setValue("Hello"),
                        new MessagePartHeader().setName("From").setValue("sender@example.com")
                ))
                .setParts(List.of(badPart));

        Message msg = new Message().setId("msg-2").setPayload(root);

        NewsItem item = gmailService.parseMessage(msg);
        assertNotNull(item);
        assertEquals("Hello", item.getTitle());
        assertEquals("", item.getPreview());
    }

    @Test
    void buildRawMimeMessageIncludesDeliverabilityHeadersAndValidRfc2047Subject() {
        String longUnicodeSubject = "Nexora Update — ".repeat(5) + "December 30, 2026";
        String mime = gmailService.buildRawMimeMessage(
                "hasindu.nexora@gmail.com",
                "reader@example.com",
                longUnicodeSubject,
                "<p>Hello</p>",
                "Hello",
                "https://nexora.hasindunawoda78.workers.dev/unsubscribe?token=abc123"
        );

        assertTrue(mime.contains("From: Nexora <hasindu.nexora@gmail.com>\r\n"));
        assertTrue(mime.contains("Reply-To: hasindu.nexora@gmail.com\r\n"));
        assertTrue(mime.contains("To: reader@example.com\r\n"));
        assertTrue(mime.contains("Date: "));
        assertTrue(mime.contains("Message-ID: <"));
        assertTrue(mime.contains("@gmail.com>\r\n"));
        assertTrue(mime.contains("List-Unsubscribe: <https://nexora.hasindunawoda78.workers.dev/unsubscribe?token=abc123>\r\n"));
        assertTrue(mime.endsWith("--\r\n"));

        for (String line : mime.split("\r\n")) {
            if (line.contains("=?UTF-8?B?")) {
                String word = line.substring(line.indexOf("=?UTF-8?B?"));
                assertTrue(word.length() <= 75, "RFC 2047 encoded-word exceeds 75 chars: " + word.length());
            }
        }
    }
}
