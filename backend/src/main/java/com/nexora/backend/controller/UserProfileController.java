package com.nexora.backend.controller;

import com.nexora.backend.dto.ChangePasswordRequest;
import com.nexora.backend.dto.DeleteAccountRequest;
import com.nexora.backend.dto.FeedSettingsResponse;
import com.nexora.backend.dto.ReadingHistoryPageResponse;
import com.nexora.backend.dto.UpdateFeedSettingsRequest;
import com.nexora.backend.dto.UpdateUserProfileRequest;
import com.nexora.backend.dto.UserCommentsPageResponse;
import com.nexora.backend.dto.UserLikesPageResponse;
import com.nexora.backend.dto.UserProfileResponse;
import com.nexora.backend.security.AuthCookieUtils;
import com.nexora.backend.security.JwtUtil;
import com.nexora.backend.security.SecurityRoles;
import com.nexora.backend.security.TokenRevocationService;
import com.nexora.backend.service.UserProfileRateLimiter;
import com.nexora.backend.service.UserProfileService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/user")
public class UserProfileController {

    private final UserProfileService userProfileService;
    private final UserProfileRateLimiter rateLimiter;
    private final JwtUtil jwtUtil;
    private final TokenRevocationService tokenRevocationService;
    private final boolean forceSecureCookie;

    public UserProfileController(
            UserProfileService userProfileService,
            UserProfileRateLimiter rateLimiter,
            JwtUtil jwtUtil,
            TokenRevocationService tokenRevocationService,
            @Value("${security.cookie-secure:false}") boolean forceSecureCookie) {
        this.userProfileService = userProfileService;
        this.rateLimiter = rateLimiter;
        this.jwtUtil = jwtUtil;
        this.tokenRevocationService = tokenRevocationService;
        this.forceSecureCookie = forceSecureCookie;
    }

    @GetMapping("/profile")
    public ResponseEntity<UserProfileResponse> getProfile(Authentication authentication) {
        return ResponseEntity.ok(userProfileService.getProfile(authentication.getName()));
    }

    @PutMapping("/profile")
    public ResponseEntity<UserProfileResponse> updateProfile(
            Authentication authentication,
            @Valid @RequestBody UpdateUserProfileRequest request) {
        return ResponseEntity.ok(userProfileService.updateProfile(authentication.getName(), request));
    }

    @PostMapping("/profile/avatar")
    public ResponseEntity<UserProfileResponse> uploadAvatar(
            Authentication authentication,
            @RequestParam("file") MultipartFile file) {
        rateLimiter.checkAvatarUploadAllowed(authentication.getName());
        return ResponseEntity.ok(userProfileService.uploadAvatar(authentication.getName(), file));
    }

    @DeleteMapping("/profile/avatar")
    public ResponseEntity<UserProfileResponse> resetAvatar(Authentication authentication) {
        return ResponseEntity.ok(userProfileService.resetAvatar(authentication.getName()));
    }

    @PostMapping("/profile/password")
    public ResponseEntity<Map<String, String>> changePassword(
            Authentication authentication,
            @Valid @RequestBody ChangePasswordRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        rateLimiter.checkPasswordActionAllowed(authentication.getName());
        int nextVersion = userProfileService.changePassword(authentication.getName(), request);
        revokeCurrentBearerOrCookieToken(httpRequest);

        String freshToken = jwtUtil.generateToken(authentication.getName(), SecurityRoles.USER, nextVersion);
        Map<String, String> body = new LinkedHashMap<>();
        body.put("message", "Password updated");
        if (freshToken != null && !freshToken.isBlank()) {
            AuthCookieUtils.addSessionCookie(httpRequest, httpResponse, freshToken, SecurityRoles.USER, forceSecureCookie);
            String csrf = httpRequest.getHeader(AuthCookieUtils.CSRF_HEADER_NAME);
            if (csrf == null || csrf.isBlank()) {
                body.put("token", freshToken);
            }
        }
        return ResponseEntity.ok(body);
    }

    @GetMapping("/history")
    public ResponseEntity<ReadingHistoryPageResponse> getReadingHistory(
            Authentication authentication,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(userProfileService.getReadingHistory(authentication.getName(), page, size));
    }

    @GetMapping("/likes")
    public ResponseEntity<UserLikesPageResponse> getLikedArticles(
            Authentication authentication,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(userProfileService.getLikedArticles(authentication.getName(), page, size));
    }

    @GetMapping("/comments")
    public ResponseEntity<UserCommentsPageResponse> getUserComments(
            Authentication authentication,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(userProfileService.getUserComments(authentication.getName(), page, size));
    }

    @GetMapping("/feed-settings")
    public ResponseEntity<FeedSettingsResponse> getFeedSettings(Authentication authentication) {
        return ResponseEntity.ok(userProfileService.getFeedSettings(authentication.getName()));
    }

    @PutMapping("/feed-settings")
    public ResponseEntity<FeedSettingsResponse> updateFeedSettings(
            Authentication authentication,
            @Valid @RequestBody UpdateFeedSettingsRequest request) {
        return ResponseEntity.ok(userProfileService.updateFeedSettings(authentication.getName(), request));
    }

    @PostMapping("/feed/reset-dismissed")
    public ResponseEntity<Map<String, Integer>> resetDismissedStories(Authentication authentication) {
        int cleared = userProfileService.resetDismissedStories(authentication.getName());
        return ResponseEntity.ok(Map.of("cleared", cleared));
    }

    @PostMapping("/profile/delete")
    public ResponseEntity<Map<String, String>> deleteAccount(
            Authentication authentication,
            @Valid @RequestBody DeleteAccountRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        rateLimiter.checkPasswordActionAllowed(authentication.getName());
        userProfileService.deleteAccount(authentication.getName(), request.getPassword());
        revokeCurrentBearerOrCookieToken(httpRequest);
        AuthCookieUtils.clearSessionCookie(httpRequest, httpResponse, forceSecureCookie);
        return ResponseEntity.ok(Map.of("message", "Account deleted"));
    }

    private void revokeCurrentBearerOrCookieToken(HttpServletRequest httpRequest) {
        String token = AuthCookieUtils.extractBearerOrCookieToken(httpRequest);
        if (token != null && !token.isBlank()) {
            long expMs = 0L;
            try {
                expMs = jwtUtil.extractExpirationMillis(token);
            } catch (Exception ignored) {
                // Fall back to default revocation TTL
            }
            tokenRevocationService.revoke(token, expMs);
        }
    }
}
