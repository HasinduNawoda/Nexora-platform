package com.nexora.backend.controller;

import com.nexora.backend.dto.NewsletterDashboardResponse;
import com.nexora.backend.dto.NewsletterDigestRequest;
import com.nexora.backend.dto.NewsletterSettingsRequest;
import com.nexora.backend.dto.NewsletterSubscribeRequest;
import com.nexora.backend.dto.NewsletterSubscribersPageResponse;
import com.nexora.backend.dto.NewsletterUnsubscribeRequest;
import com.nexora.backend.dto.NewsletterUserPreferenceRequest;
import com.nexora.backend.dto.NewsletterUserStatusResponse;
import com.nexora.backend.security.ClientIpUtils;
import com.nexora.backend.service.NewsletterService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class NewsletterController {

    private final NewsletterService newsletterService;
    private final boolean trustProxyHeaders;

    public NewsletterController(
            NewsletterService newsletterService,
            @Value("${chat.trust-proxy-headers:false}") boolean trustProxyHeaders) {
        this.newsletterService = newsletterService;
        this.trustProxyHeaders = trustProxyHeaders;
    }

    @PostMapping("/api/newsletter/subscribe")
    public ResponseEntity<Map<String, String>> subscribe(
            @Valid @RequestBody NewsletterSubscribeRequest request,
            HttpServletRequest httpRequest,
            Authentication authentication) {
        String clientIp = ClientIpUtils.resolve(httpRequest, trustProxyHeaders);
        newsletterService.subscribePublic(
                request.getEmail(),
                request.getWebsite(),
                clientIp,
                httpRequest.getHeader("User-Agent"),
                authentication
        );
        return ResponseEntity.ok(Map.of(
                "message", "You're subscribed to Nexora daily updates."
        ));
    }

    @PostMapping("/api/newsletter/unsubscribe")
    public ResponseEntity<Map<String, String>> unsubscribe(
            @Valid @RequestBody NewsletterUnsubscribeRequest request,
            HttpServletRequest httpRequest) {
        String clientIp = ClientIpUtils.resolve(httpRequest, trustProxyHeaders);
        boolean updated = newsletterService.unsubscribeByToken(request.getToken(), clientIp);
        if (!updated) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("error", "Invalid or expired unsubscribe link."));
        }
        return ResponseEntity.ok(Map.of(
                "message", "You have been unsubscribed from Nexora daily email updates."
        ));
    }

    @GetMapping("/api/user/newsletter")
    public ResponseEntity<NewsletterUserStatusResponse> getUserNewsletterStatus(Authentication authentication) {
        return ResponseEntity.ok(newsletterService.getReaderStatus(authentication.getName()));
    }

    @PutMapping("/api/user/newsletter")
    public ResponseEntity<NewsletterUserStatusResponse> updateUserNewsletterPreference(
            Authentication authentication,
            @RequestBody NewsletterUserPreferenceRequest request) {
        return ResponseEntity.ok(newsletterService.updateReaderPreference(
                authentication.getName(),
                request != null && request.isSubscribed()
        ));
    }

    @GetMapping("/api/admin/newsletter")
    public ResponseEntity<NewsletterDashboardResponse> getAdminDashboard() {
        return ResponseEntity.ok(newsletterService.getAdminDashboard());
    }

    @PostMapping("/api/admin/newsletter/preview")
    public ResponseEntity<Map<String, String>> previewDigest(
            @Valid @RequestBody NewsletterDigestRequest request) {
        var rendered = newsletterService.previewDigest(
                request.getArticleIds(),
                request.getLeadSummary(),
                request.getSubject()
        );
        return ResponseEntity.ok(Map.of(
                "subject", rendered.subject(),
                "htmlBody", rendered.htmlBody()
        ));
    }

    @PutMapping("/api/admin/newsletter/settings")
    public ResponseEntity<NewsletterDashboardResponse.SettingsDto> updateSettings(
            @Valid @RequestBody NewsletterSettingsRequest request) {
        return ResponseEntity.ok(newsletterService.updateSettings(request));
    }

    @PostMapping("/api/admin/newsletter/send")
    public ResponseEntity<NewsletterDashboardResponse.CampaignDto> sendDigest(
            @Valid @RequestBody NewsletterDigestRequest request) {
        return ResponseEntity.ok(newsletterService.sendManualDigest(
                request.getArticleIds(),
                request.getLeadSummary(),
                request.getSubject()
        ));
    }

    @GetMapping("/api/admin/newsletter/subscribers")
    public ResponseEntity<NewsletterSubscribersPageResponse> listSubscribers(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String q) {
        return ResponseEntity.ok(newsletterService.listSubscribers(page, size, q));
    }

    @DeleteMapping("/api/admin/newsletter/subscribers/{id}")
    public ResponseEntity<Void> removeSubscriber(@PathVariable Long id) {
        newsletterService.removeSubscriber(id);
        return ResponseEntity.noContent().build();
    }
}
