package com.nexora.backend.service;

import com.nexora.backend.dto.ChangePasswordRequest;
import com.nexora.backend.dto.FeedSettingsResponse;
import com.nexora.backend.dto.LikedArticleResponse;
import com.nexora.backend.dto.ReadingHistoryItemResponse;
import com.nexora.backend.dto.ReadingHistoryPageResponse;
import com.nexora.backend.dto.UpdateFeedSettingsRequest;
import com.nexora.backend.dto.UpdateUserProfileRequest;
import com.nexora.backend.dto.UserCommentActivityResponse;
import com.nexora.backend.dto.UserCommentsPageResponse;
import com.nexora.backend.dto.UserLikesPageResponse;
import com.nexora.backend.dto.UserProfileResponse;
import com.nexora.backend.entity.Article;
import com.nexora.backend.entity.ArticleComment;
import com.nexora.backend.entity.Category;
import com.nexora.backend.entity.InteractionType;
import com.nexora.backend.entity.ReaderUser;
import com.nexora.backend.entity.UserArticleInteraction;
import com.nexora.backend.entity.UserArticleState;
import com.nexora.backend.entity.UserPreference;
import com.nexora.backend.repository.ArticleCommentRepository;
import com.nexora.backend.repository.ArticleRepository;
import com.nexora.backend.repository.ReaderUserRepository;
import com.nexora.backend.repository.UserArticleInteractionRepository;
import com.nexora.backend.repository.UserArticleStateRepository;
import com.nexora.backend.repository.UserPreferenceRepository;
import com.nexora.backend.security.MediaValidationUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class UserProfileService {

    private static final Logger log = LoggerFactory.getLogger(UserProfileService.class);
    private static final long MAX_AVATAR_BYTES = 2L * 1024 * 1024;
    private static final int MAX_DB_FALLBACK_AVATAR_BYTES = 512 * 1024;
    private static final int MAX_HISTORY_FETCH = 250;
    private static final int MAX_HISTORY_PAGE_SIZE = 50;

    private static final Set<String> ALLOWED_AVATAR_TYPES = Set.of(
            "image/png",
            "image/jpeg",
            "image/webp",
            "image/gif"
    );

    private static final Set<InteractionType> HISTORY_EVENTS = EnumSet.of(
            InteractionType.CLICK,
            InteractionType.READ_COMPLETE,
            InteractionType.BOOKMARK,
            InteractionType.LIKE,
            InteractionType.COMMENT
    );

    private final ReaderUserRepository readerUserRepository;
    private final UserArticleInteractionRepository interactionRepository;
    private final UserArticleStateRepository stateRepository;
    private final ArticleCommentRepository commentRepository;
    private final ArticleRepository articleRepository;
    private final UserPreferenceRepository userPreferenceRepository;
    private final CloudinaryService cloudinaryService;
    private final PasswordEncoder passwordEncoder;
    private final boolean cloudinaryConfigured;

    @Autowired(required = false)
    private NewsletterService newsletterService;

    public UserProfileService(
            ReaderUserRepository readerUserRepository,
            UserArticleInteractionRepository interactionRepository,
            UserArticleStateRepository stateRepository,
            ArticleCommentRepository commentRepository,
            ArticleRepository articleRepository,
            UserPreferenceRepository userPreferenceRepository,
            CloudinaryService cloudinaryService,
            PasswordEncoder passwordEncoder,
            @Value("${cloudinary.cloud-name:}") String cloudName,
            @Value("${cloudinary.api-key:}") String apiKey,
            @Value("${cloudinary.api-secret:}") String apiSecret) {
        this.readerUserRepository = readerUserRepository;
        this.interactionRepository = interactionRepository;
        this.stateRepository = stateRepository;
        this.commentRepository = commentRepository;
        this.articleRepository = articleRepository;
        this.userPreferenceRepository = userPreferenceRepository;
        this.cloudinaryService = cloudinaryService;
        this.passwordEncoder = passwordEncoder;
        this.cloudinaryConfigured = cloudName != null && !cloudName.isBlank()
                && apiKey != null && !apiKey.isBlank()
                && apiSecret != null && !apiSecret.isBlank();
    }

    @Transactional(readOnly = true)
    public UserProfileResponse getProfile(String username) {
        ReaderUser user = requireReaderUser(username);
        return toProfileResponse(user);
    }

    @Transactional
    public UserProfileResponse updateProfile(String username, UpdateUserProfileRequest request) {
        ReaderUser user = requireReaderUser(username);
        String previousEmail = user.getEmail();
        if (request != null) {
            if (request.getEmail() != null) {
                String trimmed = request.getEmail().trim().toLowerCase(Locale.ROOT);
                if (trimmed.isEmpty()) {
                    user.setEmail(null);
                } else {
                    readerUserRepository.findByEmailIgnoreCase(trimmed).ifPresent(existing -> {
                        if (!existing.getId().equals(user.getId())) {
                            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email address is already in use");
                        }
                    });
                    user.setEmail(trimmed);
                }
            }
            if (request.isRemoveAvatar()) {
                user.setAvatarUrl(null);
            }
        }
        ReaderUser saved = readerUserRepository.save(user);
        if (newsletterService != null) {
            newsletterService.syncSubscriberOnProfileEmailChange(saved, previousEmail, saved.getEmail());
        }
        return toProfileResponse(saved);
    }

    @Transactional
    public UserProfileResponse uploadAvatar(String username, MultipartFile file) {
        ReaderUser user = requireReaderUser(username);
        String normalizedType = MediaValidationUtils.normalizeMimeType(file.getContentType());
        byte[] sanitizedBytes = validateAndSanitizeAvatarFile(file, normalizedType);
        String storedUrl = resolveStoredAvatarUrl(file, sanitizedBytes, normalizedType);
        user.setAvatarUrl(storedUrl);
        ReaderUser saved = readerUserRepository.save(user);
        return toProfileResponse(saved);
    }

    @Transactional
    public UserProfileResponse resetAvatar(String username) {
        ReaderUser user = requireReaderUser(username);
        user.setAvatarUrl(null);
        ReaderUser saved = readerUserRepository.save(user);
        return toProfileResponse(saved);
    }

    @Transactional
    public int changePassword(String username, ChangePasswordRequest request) {
        ReaderUser user = requireReaderUser(username);
        if (request == null || request.getCurrentPassword() == null || request.getNewPassword() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password fields are required");
        }
        if (!passwordEncoder.matches(request.getCurrentPassword(), user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Current password is incorrect");
        }
        if (passwordEncoder.matches(request.getNewPassword(), user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "New password must differ from current password");
        }
        int nextVersion = user.getTokenVersion() + 1;
        user.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        user.setTokenVersion(nextVersion);
        readerUserRepository.save(user);
        return nextVersion;
    }

    @Transactional(readOnly = true)
    public ReadingHistoryPageResponse getReadingHistory(String username, int page, int size) {
        ReaderUser user = requireReaderUser(username);
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), MAX_HISTORY_PAGE_SIZE);

        List<UserArticleInteraction> events = interactionRepository.findRecentPublishedHistory(
                user.getId(),
                HISTORY_EVENTS,
                PageRequest.of(0, MAX_HISTORY_FETCH)
        );

        Map<Long, HistoryAccumulator> deduplicated = new LinkedHashMap<>();
        for (UserArticleInteraction event : events) {
            Article article = event.getArticle();
            if (article == null || article.getId() == null) {
                continue;
            }
            HistoryAccumulator acc = deduplicated.computeIfAbsent(
                    article.getId(),
                    k -> new HistoryAccumulator(article, event)
            );
            acc.merge(event);
        }

        List<ReadingHistoryItemResponse> allItems = deduplicated.values().stream()
                .map(HistoryAccumulator::toResponse)
                .toList();

        long totalElements = allItems.size();
        int totalPages = totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / safeSize);
        int fromIndex = Math.min(safePage * safeSize, allItems.size());
        int toIndex = Math.min(fromIndex + safeSize, allItems.size());
        List<ReadingHistoryItemResponse> slice = new ArrayList<>(allItems.subList(fromIndex, toIndex));

        return new ReadingHistoryPageResponse(slice, safePage, totalPages, totalElements);
    }

    @Transactional(readOnly = true)
    public UserLikesPageResponse getLikedArticles(String username, int page, int size) {
        ReaderUser user = requireReaderUser(username);
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), MAX_HISTORY_PAGE_SIZE);

        Page<UserArticleState> result = stateRepository.findPublishedLikesByUserId(
                user.getId(),
                PageRequest.of(safePage, safeSize)
        );

        List<LikedArticleResponse> items = result.getContent().stream()
                .map(state -> {
                    Article a = state.getArticle();
                    List<String> categoryNames = a.getCategories() != null
                            ? a.getCategories().stream()
                                    .map(Category::getName)
                                    .filter(name -> name != null && !name.isBlank())
                                    .distinct()
                                    .toList()
                            : List.of();
                    return new LikedArticleResponse(
                            a.getId(),
                            a.getTitle(),
                            a.getSlug(),
                            a.getExcerpt(),
                            a.getAuthor(),
                            a.getDate() != null ? a.getDate().toString() : null,
                            a.getReadTime(),
                            a.getViews() != null ? a.getViews() : 0L,
                            a.getCommentCount(),
                            a.getImagePath(),
                            categoryNames,
                            state.getUpdatedAt() != null ? state.getUpdatedAt().toString() : null
                    );
                })
                .toList();

        return new UserLikesPageResponse(items, result.getNumber(), result.getTotalPages(), result.getTotalElements());
    }

    @Transactional(readOnly = true)
    public UserCommentsPageResponse getUserComments(String username, int page, int size) {
        ReaderUser user = requireReaderUser(username);
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), MAX_HISTORY_PAGE_SIZE);

        Page<ArticleComment> result = commentRepository.findPublishedByReaderUserId(
                user.getId(),
                PageRequest.of(safePage, safeSize)
        );

        List<UserCommentActivityResponse> items = result.getContent().stream()
                .map(c -> new UserCommentActivityResponse(
                        c.getId(),
                        c.getArticle().getId(),
                        c.getArticle().getTitle(),
                        c.getArticle().getSlug(),
                        c.getBody(),
                        c.getCreatedAt() != null ? c.getCreatedAt().toString() : null
                ))
                .toList();

        return new UserCommentsPageResponse(items, result.getNumber(), result.getTotalPages(), result.getTotalElements());
    }

    @Transactional
    public FeedSettingsResponse getFeedSettings(String username) {
        ReaderUser user = requireReaderUser(username);
        UserPreference pref = userPreferenceRepository.findByUserId(user.getId())
                .orElseGet(() -> {
                    UserPreference created = new UserPreference();
                    created.setUser(user);
                    return userPreferenceRepository.save(created);
                });
        long dismissedCount = stateRepository.countByUserIdAndDismissedTrue(user.getId());
        return new FeedSettingsResponse(
                pref.isEmaWidgetEnabled(),
                pref.isHighlightAskEnabled(),
                pref.getReadingFontSize().name(),
                dismissedCount
        );
    }

    @Transactional
    public FeedSettingsResponse updateFeedSettings(String username, UpdateFeedSettingsRequest request) {
        ReaderUser user = requireReaderUser(username);
        UserPreference pref = userPreferenceRepository.findByUserId(user.getId())
                .orElseGet(() -> {
                    UserPreference created = new UserPreference();
                    created.setUser(user);
                    return created;
                });
        pref.setEmaWidgetEnabled(request.getEmaWidgetEnabled());
        pref.setHighlightAskEnabled(request.getHighlightAskEnabled());
        pref.setReadingFontSize(request.getReadingFontSize());
        UserPreference saved = userPreferenceRepository.save(pref);
        long dismissedCount = stateRepository.countByUserIdAndDismissedTrue(user.getId());
        return new FeedSettingsResponse(
                saved.isEmaWidgetEnabled(),
                saved.isHighlightAskEnabled(),
                saved.getReadingFontSize().name(),
                dismissedCount
        );
    }

    @Transactional
    public int resetDismissedStories(String username) {
        ReaderUser user = requireReaderUser(username);
        return stateRepository.clearDismissedByUserId(user.getId());
    }

    @Transactional
    public void deleteAccount(String username, String password) {
        ReaderUser user = requireReaderUser(username);
        if (password == null || password.isBlank() || !passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password is incorrect");
        }

        List<ArticleComment> comments = commentRepository.findByReaderUserId(user.getId());
        if (comments != null && !comments.isEmpty()) {
            Map<Long, Article> affectedArticles = new LinkedHashMap<>();
            List<Long> commentIds = new ArrayList<>();
            for (ArticleComment c : comments) {
                if (c.getId() != null) {
                    commentIds.add(c.getId());
                }
                Article article = c.getArticle();
                if (article != null && article.getId() != null) {
                    affectedArticles.putIfAbsent(article.getId(), article);
                }
            }
            if (!commentIds.isEmpty()) {
                commentRepository.deleteByParentCommentIdIn(commentIds);
            }
            commentRepository.deleteAllInBatch(comments);
            commentRepository.flush();
            for (Article article : affectedArticles.values()) {
                long updatedCount = commentRepository.countByArticleId(article.getId());
                article.setCommentCount(updatedCount);
                articleRepository.updateCommentCount(article.getId(), updatedCount);
            }
        }

        interactionRepository.deleteByUserId(user.getId());
        stateRepository.deleteByUserId(user.getId());
        if (newsletterService != null) {
            newsletterService.deleteSubscriberForReader(user.getId());
        }

        userPreferenceRepository.findByUserId(user.getId()).ifPresent(pref -> {
            if (pref.getPreferredCategories() != null) {
                pref.getPreferredCategories().clear();
            }
            userPreferenceRepository.delete(pref);
            userPreferenceRepository.flush();
        });

        readerUserRepository.delete(user);
    }

    private String resolveStoredAvatarUrl(MultipartFile originalFile, byte[] sanitizedBytes, String mimeType) {
        if (cloudinaryConfigured) {
            try {
                MultipartFile uploadTarget = new MultipartFile() {
                    @Override public String getName() { return originalFile.getName(); }
                    @Override public String getOriginalFilename() { return originalFile.getOriginalFilename(); }
                    @Override public String getContentType() { return mimeType; }
                    @Override public boolean isEmpty() { return sanitizedBytes.length == 0; }
                    @Override public long getSize() { return sanitizedBytes.length; }
                    @Override public byte[] getBytes() { return sanitizedBytes.clone(); }
                    @Override public java.io.InputStream getInputStream() { return new java.io.ByteArrayInputStream(sanitizedBytes); }
                    @Override public void transferTo(java.io.File dest) throws IOException {
                        java.nio.file.Files.write(dest.toPath(), sanitizedBytes);
                    }
                };
                String uploaded = cloudinaryService.uploadFile(uploadTarget);
                if (uploaded != null && uploaded.startsWith("https://")) {
                    return uploaded;
                }
            } catch (IOException ex) {
                log.warn("Cloudinary avatar upload failed, checking fallback storage: {}", ex.getMessage());
            }
        }

        if (sanitizedBytes.length > MAX_DB_FALLBACK_AVATAR_BYTES) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Avatar image is too large (max 512 KB when CDN storage is disabled)"
            );
        }
        return "data:" + mimeType + ";base64," + Base64.getEncoder().encodeToString(sanitizedBytes);
    }

    private byte[] validateAndSanitizeAvatarFile(MultipartFile file, String contentType) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Image file is required");
        }
        if (file.getSize() > MAX_AVATAR_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Avatar image must be 2 MB or smaller");
        }
        if (!ALLOWED_AVATAR_TYPES.contains(contentType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only PNG, JPEG, WEBP, or GIF images are allowed");
        }
        if (MediaValidationUtils.hasBlockedExtension(file.getOriginalFilename())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported image extension");
        }
        try {
            byte[] bytes = file.getBytes();
            byte[] sanitized = MediaValidationUtils.sanitizeImageForStorage(bytes, contentType);
            if (sanitized == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid image file content");
            }
            return sanitized;
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not read image upload");
        }
    }

    private ReaderUser requireReaderUser(String username) {
        if (username == null || username.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unauthorized");
        }
        return readerUserRepository.findByUsernameNormalized(username.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Reader account not found"));
    }

    private UserProfileResponse toProfileResponse(ReaderUser user) {
        return new UserProfileResponse(
                user.getUsername(),
                user.getEmail(),
                user.getAvatarUrl(),
                user.getCreatedAt() != null ? user.getCreatedAt().toString() : null
        );
    }

    private static final class HistoryAccumulator {
        private final Article article;
        private final UserArticleInteraction latest;
        private boolean completed;
        private Integer maxScrollPercent;
        private Integer maxDwellSeconds;

        private HistoryAccumulator(Article article, UserArticleInteraction latest) {
            this.article = article;
            this.latest = latest;
            this.completed = latest.getEventType() == InteractionType.READ_COMPLETE;
            this.maxScrollPercent = latest.getScrollPercent();
            this.maxDwellSeconds = latest.getDwellSeconds();
        }

        private void merge(UserArticleInteraction event) {
            if (event.getEventType() == InteractionType.READ_COMPLETE) {
                completed = true;
            }
            if (event.getScrollPercent() != null &&
                    (maxScrollPercent == null || event.getScrollPercent() > maxScrollPercent)) {
                maxScrollPercent = event.getScrollPercent();
            }
            if (event.getDwellSeconds() != null &&
                    (maxDwellSeconds == null || event.getDwellSeconds() > maxDwellSeconds)) {
                maxDwellSeconds = event.getDwellSeconds();
            }
        }

        private ReadingHistoryItemResponse toResponse() {
            List<String> categoryNames = article.getCategories() != null
                    ? article.getCategories().stream()
                            .map(Category::getName)
                            .filter(name -> name != null && !name.isBlank())
                            .distinct()
                            .toList()
                    : List.of();
            return new ReadingHistoryItemResponse(
                    article.getId(),
                    article.getTitle(),
                    article.getSlug(),
                    article.getExcerpt(),
                    article.getAuthor(),
                    article.getDate() != null ? article.getDate().toString() : null,
                    article.getReadTime(),
                    article.getViews() != null ? article.getViews() : 0L,
                    article.getCommentCount(),
                    article.getImagePath(),
                    categoryNames,
                    latest.getEventType() != null ? latest.getEventType().name() : null,
                    completed,
                    maxScrollPercent,
                    maxDwellSeconds,
                    latest.getCreatedAt() != null ? latest.getCreatedAt().toString() : null
            );
        }
    }
}
