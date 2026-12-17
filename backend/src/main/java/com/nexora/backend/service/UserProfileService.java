package com.nexora.backend.service;

import com.nexora.backend.dto.ReadingHistoryItemResponse;
import com.nexora.backend.dto.ReadingHistoryPageResponse;
import com.nexora.backend.dto.UpdateUserProfileRequest;
import com.nexora.backend.dto.UserProfileResponse;
import com.nexora.backend.entity.Article;
import com.nexora.backend.entity.Category;
import com.nexora.backend.entity.InteractionType;
import com.nexora.backend.entity.ReaderUser;
import com.nexora.backend.entity.UserArticleInteraction;
import com.nexora.backend.repository.ReaderUserRepository;
import com.nexora.backend.repository.UserArticleInteractionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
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
            "image/jpg",
            "image/webp",
            "image/gif"
    );

    private static final Set<String> BLOCKED_EXTENSIONS = Set.of(
            ".svg", ".html", ".htm", ".xhtml", ".js", ".mjs", ".php", ".exe"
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
    private final CloudinaryService cloudinaryService;
    private final boolean cloudinaryConfigured;

    public UserProfileService(
            ReaderUserRepository readerUserRepository,
            UserArticleInteractionRepository interactionRepository,
            CloudinaryService cloudinaryService,
            @Value("${cloudinary.cloud-name:}") String cloudName,
            @Value("${cloudinary.api-key:}") String apiKey,
            @Value("${cloudinary.api-secret:}") String apiSecret) {
        this.readerUserRepository = readerUserRepository;
        this.interactionRepository = interactionRepository;
        this.cloudinaryService = cloudinaryService;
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
        if (request != null) {
            if (request.getEmail() != null) {
                String trimmed = request.getEmail().trim().toLowerCase(Locale.ROOT);
                user.setEmail(trimmed.isEmpty() ? null : trimmed);
            }
            if (request.isRemoveAvatar()) {
                user.setAvatarUrl(null);
            }
        }
        ReaderUser saved = readerUserRepository.save(user);
        return toProfileResponse(saved);
    }

    @Transactional
    public UserProfileResponse uploadAvatar(String username, MultipartFile file) {
        ReaderUser user = requireReaderUser(username);
        validateAvatarFile(file);

        String normalizedType = normalizeMimeType(file.getContentType());
        String storedUrl = resolveStoredAvatarUrl(file, normalizedType);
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

    private String resolveStoredAvatarUrl(MultipartFile file, String mimeType) {
        if (cloudinaryConfigured) {
            try {
                String uploaded = cloudinaryService.uploadFile(file);
                if (uploaded != null && uploaded.startsWith("https://")) {
                    return uploaded;
                }
            } catch (IOException ex) {
                log.warn("Cloudinary avatar upload failed, checking fallback storage: {}", ex.getMessage());
            }
        }

        try {
            byte[] bytes = file.getBytes();
            if (bytes.length > MAX_DB_FALLBACK_AVATAR_BYTES) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Avatar image is too large (max 512 KB when CDN storage is disabled)"
                );
            }
            return "data:" + mimeType + ";base64," + Base64.getEncoder().encodeToString(bytes);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not process avatar image");
        }
    }

    private void validateAvatarFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Image file is required");
        }
        if (file.getSize() > MAX_AVATAR_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Avatar image must be 2 MB or smaller");
        }
        String contentType = normalizeMimeType(file.getContentType());
        if (!ALLOWED_AVATAR_TYPES.contains(contentType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only PNG, JPEG, WEBP, or GIF images are allowed");
        }
        String filename = file.getOriginalFilename();
        if (filename != null) {
            String lower = filename.trim().toLowerCase(Locale.ROOT);
            for (String blocked : BLOCKED_EXTENSIONS) {
                if (lower.endsWith(blocked)) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported image extension");
                }
            }
        }
        try {
            byte[] bytes = file.getBytes();
            if (!hasValidImageSignature(bytes, contentType)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid image file content");
            }
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not read image upload");
        }
    }

    private String normalizeMimeType(String raw) {
        if (raw == null) {
            return "";
        }
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        return "image/jpg".equals(lower) ? "image/jpeg" : lower;
    }

    private boolean hasValidImageSignature(byte[] bytes, String mimeType) {
        if (bytes == null || bytes.length < 4) {
            return false;
        }
        return switch (mimeType) {
            case "image/png" -> bytes.length >= 8
                    && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 0x50
                    && bytes[2] == 0x4E && bytes[3] == 0x47;
            case "image/jpeg" -> (bytes[0] & 0xFF) == 0xFF
                    && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF;
            case "image/gif" -> bytes.length >= 6
                    && bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == '8';
            case "image/webp" -> bytes.length >= 12
                    && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                    && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P';
            default -> false;
        };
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
