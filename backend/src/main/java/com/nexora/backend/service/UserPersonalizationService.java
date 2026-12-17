package com.nexora.backend.service;

import com.nexora.backend.dto.BookmarkedArticleResponse;
import com.nexora.backend.dto.BookmarksPageResponse;
import com.nexora.backend.dto.UserArticleStateResponse;
import com.nexora.backend.dto.UserInteractionRequest;
import com.nexora.backend.dto.UserPreferencesRequest;
import com.nexora.backend.dto.UserPreferencesResponse;
import com.nexora.backend.entity.Article;
import com.nexora.backend.entity.ArticleStatus;
import com.nexora.backend.entity.Category;
import com.nexora.backend.entity.InteractionType;
import com.nexora.backend.entity.ReaderUser;
import com.nexora.backend.entity.UserArticleInteraction;
import com.nexora.backend.entity.UserArticleState;
import com.nexora.backend.entity.UserPreference;
import com.nexora.backend.repository.ArticleRepository;
import com.nexora.backend.repository.CategoryRepository;
import com.nexora.backend.repository.ReaderUserRepository;
import com.nexora.backend.repository.UserArticleInteractionRepository;
import com.nexora.backend.repository.UserArticleStateRepository;
import com.nexora.backend.repository.UserPreferenceRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class UserPersonalizationService {

    private static final int MAX_BOOKMARK_PAGE_SIZE = 50;

    private final ReaderUserRepository readerUserRepository;
    private final UserPreferenceRepository userPreferenceRepository;
    private final CategoryRepository categoryRepository;
    private final ArticleRepository articleRepository;
    private final UserArticleInteractionRepository interactionRepository;
    private final UserArticleStateRepository stateRepository;

    public UserPersonalizationService(
            ReaderUserRepository readerUserRepository,
            UserPreferenceRepository userPreferenceRepository,
            CategoryRepository categoryRepository,
            ArticleRepository articleRepository,
            UserArticleInteractionRepository interactionRepository,
            UserArticleStateRepository stateRepository) {
        this.readerUserRepository = readerUserRepository;
        this.userPreferenceRepository = userPreferenceRepository;
        this.categoryRepository = categoryRepository;
        this.articleRepository = articleRepository;
        this.interactionRepository = interactionRepository;
        this.stateRepository = stateRepository;
    }

    @Transactional
    public UserPreferencesResponse getPreferences(String username) {
        ReaderUser user = requireReaderUser(username);
        UserPreference pref = userPreferenceRepository.findByUserId(user.getId())
                .orElseGet(() -> createDefaultPreference(user));
        return toPreferencesResponse(pref);
    }

    @Transactional
    public UserPreferencesResponse updatePreferences(String username, UserPreferencesRequest request) {
        ReaderUser user = requireReaderUser(username);
        UserPreference pref = userPreferenceRepository.findByUserId(user.getId())
                .orElseGet(() -> createDefaultPreference(user));

        List<Category> resolvedCategories = new ArrayList<>();
        if (request.getCategoryIds() != null && !request.getCategoryIds().isEmpty()) {
            Set<Long> uniqueIds = request.getCategoryIds().stream()
                    .filter(Objects::nonNull)
                    .filter(id -> id > 0)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            if (!uniqueIds.isEmpty()) {
                resolvedCategories.addAll(categoryRepository.findAllById(uniqueIds));
            }
        }

        pref.setPreferredCategories(resolvedCategories);
        pref.setPreferredDepth(request.getPreferredDepth());
        pref.setPreferredTechLevel(request.getPreferredTechLevel());
        pref.setPreferredMediaFormat(request.getPreferredMediaFormat());
        pref.setOnboardingCompleted(request.isOnboardingCompleted());

        UserPreference saved = userPreferenceRepository.save(pref);
        return toPreferencesResponse(saved);
    }

    @Transactional(readOnly = true)
    public UserArticleStateResponse getArticleState(String username, Long articleId) {
        ReaderUser user = requireReaderUser(username);
        Article article = articleRepository.findByIdAndStatus(articleId, ArticleStatus.PUBLISHED)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Article not found"));

        return stateRepository.findByUserIdAndArticleId(user.getId(), article.getId())
                .map(s -> toStateResponse(article.getId(), s))
                .orElseGet(() -> new UserArticleStateResponse(article.getId(), false, false, false, false));
    }

    @Transactional(readOnly = true)
    public BookmarksPageResponse getBookmarks(String username, int page, int size) {
        ReaderUser user = requireReaderUser(username);
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), MAX_BOOKMARK_PAGE_SIZE);

        Page<UserArticleState> result = stateRepository.findPublishedBookmarksByUserId(
                user.getId(),
                PageRequest.of(safePage, safeSize)
        );

        List<BookmarkedArticleResponse> items = result.getContent().stream()
                .map(this::toBookmarkedResponse)
                .toList();

        return new BookmarksPageResponse(
                items,
                result.getNumber(),
                result.getTotalPages(),
                result.getTotalElements()
        );
    }

    @Transactional
    public UserArticleStateResponse recordInteraction(String username, UserInteractionRequest request) {
        ReaderUser user = requireReaderUser(username);
        Article article = articleRepository.findByIdAndStatus(request.getArticleId(), ArticleStatus.PUBLISHED)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Article not found"));

        UserArticleInteraction event = buildInteraction(user, article, request);
        interactionRepository.save(event);

        UserArticleState state = applyStateTransition(user, article, request.getEventType());
        return toStateResponse(article.getId(), state);
    }

    @Transactional
    public int recordInteractionBatch(String username, List<UserInteractionRequest> requests) {
        ReaderUser user = requireReaderUser(username);
        Set<Long> articleIds = requests.stream()
                .map(UserInteractionRequest::getArticleId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        if (articleIds.isEmpty()) {
            return 0;
        }

        Map<Long, Article> publishedById = articleRepository
                .findByIdInAndStatus(articleIds, ArticleStatus.PUBLISHED)
                .stream()
                .collect(Collectors.toMap(Article::getId, Function.identity()));

        List<UserArticleInteraction> toSave = new ArrayList<>();
        for (UserInteractionRequest req : requests) {
            Article article = publishedById.get(req.getArticleId());
            if (article == null) {
                continue;
            }
            toSave.add(buildInteraction(user, article, req));
            if (req.getEventType() != InteractionType.IMPRESSION && req.getEventType() != InteractionType.CLICK) {
                applyStateTransition(user, article, req.getEventType());
            }
        }

        if (!toSave.isEmpty()) {
            interactionRepository.saveAll(toSave);
        }
        return toSave.size();
    }

    private ReaderUser requireReaderUser(String username) {
        if (username == null || username.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unauthorized");
        }
        return readerUserRepository.findByUsernameNormalized(username.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Reader account not found"));
    }

    private UserPreference createDefaultPreference(ReaderUser user) {
        UserPreference pref = new UserPreference();
        pref.setUser(user);
        return userPreferenceRepository.save(pref);
    }

    private UserArticleInteraction buildInteraction(ReaderUser user, Article article, UserInteractionRequest req) {
        UserArticleInteraction event = new UserArticleInteraction();
        event.setUser(user);
        event.setArticle(article);
        event.setEventType(req.getEventType());
        event.setDwellSeconds(req.getDwellSeconds());
        event.setScrollPercent(req.getScrollPercent());
        return event;
    }

    private UserArticleState applyStateTransition(ReaderUser user, Article article, InteractionType type) {
        UserArticleState state = stateRepository.findByUserIdAndArticleId(user.getId(), article.getId())
                .orElseGet(() -> {
                    UserArticleState created = new UserArticleState();
                    created.setUser(user);
                    created.setArticle(article);
                    return created;
                });

        switch (type) {
            case BOOKMARK -> state.setBookmarked(true);
            case UNBOOKMARK -> state.setBookmarked(false);
            case LIKE -> {
                state.setLiked(true);
                state.setDismissed(false);
            }
            case UNLIKE -> state.setLiked(false);
            case DISMISS -> state.setDismissed(true);
            case READ_COMPLETE -> state.setCompleted(true);
            case CLICK, IMPRESSION, ASK_EMA, COMMENT -> {
                // Append-only telemetry; state row touched only if already created or first view.
            }
        }
        return stateRepository.save(state);
    }

    private UserPreferencesResponse toPreferencesResponse(UserPreference pref) {
        List<Long> ids = pref.getPreferredCategories().stream().map(Category::getId).toList();
        List<String> names = pref.getPreferredCategories().stream().map(Category::getName).toList();
        return new UserPreferencesResponse(
                ids,
                names,
                pref.getPreferredDepth(),
                pref.getPreferredTechLevel(),
                pref.getPreferredMediaFormat(),
                pref.isOnboardingCompleted(),
                pref.getUpdatedAt() != null ? pref.getUpdatedAt().toString() : null
        );
    }

    private UserArticleStateResponse toStateResponse(Long articleId, UserArticleState state) {
        return new UserArticleStateResponse(
                articleId,
                state.isBookmarked(),
                state.isLiked(),
                state.isDismissed(),
                state.isCompleted()
        );
    }

    private BookmarkedArticleResponse toBookmarkedResponse(UserArticleState state) {
        Article a = state.getArticle();
        List<String> categoryNames = a.getCategories() != null
                ? a.getCategories().stream()
                        .map(Category::getName)
                        .filter(name -> name != null && !name.isBlank())
                        .distinct()
                        .toList()
                : List.of();
        return new BookmarkedArticleResponse(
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
    }
}
