package com.nexora.backend.service;

import com.nexora.backend.dto.RecommendationsResponse;
import com.nexora.backend.dto.RecommendedArticleResponse;
import com.nexora.backend.entity.Article;
import com.nexora.backend.entity.ArticleStatus;
import com.nexora.backend.entity.Category;
import com.nexora.backend.entity.InteractionType;
import com.nexora.backend.entity.ReaderUser;
import com.nexora.backend.entity.UserArticleInteraction;
import com.nexora.backend.entity.UserPreference;
import com.nexora.backend.repository.ArticleMlRepository;
import com.nexora.backend.repository.ArticleRepository;
import com.nexora.backend.repository.ReaderUserRepository;
import com.nexora.backend.repository.UserArticleInteractionRepository;
import com.nexora.backend.repository.UserArticleStateRepository;
import com.nexora.backend.repository.UserPreferenceRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Two-stage personalized recommender:
 * Stage 1: Fast pgvector cosine candidate retrieval + recent published pool (excluding dismissed/completed).
 * Stage 2: Python FastAPI ML re-ranking + MMR diversity (with deterministic Java fallback if ML service is offline).
 */
@Service
public class RecommendationService {

    private static final int STAGE1_VECTOR_LIMIT = 40;
    private static final int STAGE1_RECENT_LIMIT = 60;
    private static final int MAX_CANDIDATES = 80;
    private static final int MAX_RECOMMEND_LIMIT = 30;
    private static final int MAX_CONCURRENT_ML_CALLS = 15;
    private static final Pattern READ_TIME_DIGITS = Pattern.compile("(\\d+)");

    private final Semaphore mlBulkhead = new Semaphore(MAX_CONCURRENT_ML_CALLS);

    private final ReaderUserRepository readerUserRepository;
    private final UserPreferenceRepository preferenceRepository;
    private final UserArticleInteractionRepository interactionRepository;
    private final UserArticleStateRepository stateRepository;
    private final ArticleRepository articleRepository;
    private final ArticleMlRepository articleMlRepository;
    private final MlServiceClient mlServiceClient;

    public RecommendationService(
            ReaderUserRepository readerUserRepository,
            UserPreferenceRepository preferenceRepository,
            UserArticleInteractionRepository interactionRepository,
            UserArticleStateRepository stateRepository,
            ArticleRepository articleRepository,
            ArticleMlRepository articleMlRepository,
            MlServiceClient mlServiceClient) {
        this.readerUserRepository = readerUserRepository;
        this.preferenceRepository = preferenceRepository;
        this.interactionRepository = interactionRepository;
        this.stateRepository = stateRepository;
        this.articleRepository = articleRepository;
        this.articleMlRepository = articleMlRepository;
        this.mlServiceClient = mlServiceClient;
    }

    @Transactional(readOnly = true)
    public RecommendationsResponse getRecommendations(String username, int requestedLimit) {
        int limit = Math.min(Math.max(1, requestedLimit), MAX_RECOMMEND_LIMIT);
        ReaderUser user = requireReaderUser(username);

        UserPreference pref = preferenceRepository.findByUserId(user.getId()).orElse(null);
        List<String> prefCategories = pref != null && pref.getPreferredCategories() != null
                ? pref.getPreferredCategories().stream().map(Category::getName).toList()
                : List.of();
        String prefDepth = pref != null ? pref.getPreferredDepth().name() : "ANY";
        String prefTech = pref != null ? pref.getPreferredTechLevel().name() : "ANY";
        String prefMedia = pref != null ? pref.getPreferredMediaFormat().name() : "BALANCED";
        boolean onboardingCompleted = pref != null && pref.isOnboardingCompleted();

        Set<Long> excludedIds = new LinkedHashSet<>(stateRepository.findExcludedArticleIdsByUserId(user.getId()));
        List<UserArticleInteraction> recentInteractions =
                interactionRepository.findTop100ByUserIdOrderByCreatedAtDesc(user.getId());

        // Hydrate embeddings for recent interactions (for user vector & Stage 1 pgvector retrieval)
        Set<Long> interactedArticleIds = new LinkedHashSet<>();
        for (UserArticleInteraction interaction : recentInteractions) {
            if (interaction.getEventType() != InteractionType.IMPRESSION && interaction.getArticle() != null) {
                interactedArticleIds.add(interaction.getArticle().getId());
            }
        }
        Map<Long, ArticleMlRepository.ArticleMlProfileRow> interactionProfiles =
                articleMlRepository.findProfilesByArticleIds(interactedArticleIds);

        List<MlServiceClient.InteractionSignalPayload> signalPayloads = new ArrayList<>();
        for (UserArticleInteraction interaction : recentInteractions) {
            if (interaction.getEventType() == InteractionType.IMPRESSION || interaction.getArticle() == null) {
                continue;
            }
            long artId = interaction.getArticle().getId();
            ArticleMlRepository.ArticleMlProfileRow row = interactionProfiles.get(artId);
            signalPayloads.add(new MlServiceClient.InteractionSignalPayload(
                    artId,
                    interaction.getEventType().name(),
                    row != null ? row.embedding() : null,
                    interaction.getCreatedAt() != null ? interaction.getCreatedAt().toString() : null
            ));
        }

        // Stage 1: Combine pgvector nearest neighbors + recent published articles
        Map<Long, Article> candidateMap = new LinkedHashMap<>();

        float[] seedVector = computeQuickUserSeedVector(prefCategories, signalPayloads);
        if (seedVector != null) {
            List<Long> vectorIds = articleMlRepository.findTopSimilarPublishedArticleIds(
                    seedVector, excludedIds, STAGE1_VECTOR_LIMIT);
            if (!vectorIds.isEmpty()) {
                for (Article a : articleRepository.findByIdInAndStatusWithCategories(vectorIds, ArticleStatus.PUBLISHED)) {
                    candidateMap.put(a.getId(), a);
                }
            }
        }

        List<Article> recentPublished = articleRepository.findRecentByStatusWithCategories(
                ArticleStatus.PUBLISHED,
                PageRequest.of(0, STAGE1_RECENT_LIMIT)
        );
        for (Article a : recentPublished) {
            if (candidateMap.size() >= MAX_CANDIDATES) {
                break;
            }
            if (!excludedIds.contains(a.getId())) {
                candidateMap.putIfAbsent(a.getId(), a);
            }
        }

        if (candidateMap.isEmpty()) {
            return new RecommendationsResponse(List.of(), "none", false, onboardingCompleted);
        }

        Map<Long, ArticleMlRepository.ArticleMlProfileRow> candidateProfiles =
                articleMlRepository.findProfilesByArticleIds(candidateMap.keySet());

        List<MlServiceClient.CandidatePayload> mlCandidates = new ArrayList<>(candidateMap.size());
        for (Article a : candidateMap.values()) {
            ArticleMlRepository.ArticleMlProfileRow mlRow = candidateProfiles.get(a.getId());
            mlCandidates.add(new MlServiceClient.CandidatePayload(
                    a.getId(),
                    extractCategoryNames(a),
                    mlRow != null ? mlRow.readingDepth() : inferDepthFromReadTime(a.getReadTime()),
                    mlRow != null ? mlRow.technicalLevel() : "PRACTITIONER",
                    mlRow != null ? mlRow.mediaFormat() : "BALANCED",
                    a.getDate() != null ? a.getDate().toString() : null,
                    a.getViews() != null ? a.getViews() : 0L,
                    mlRow != null ? mlRow.embedding() : null
            ));
        }

        // Stage 2: Call Python FastAPI ML Service behind a bounded bulkhead; fall back gracefully if busy or offline
        Optional<MlServiceClient.MlRecommendResult> mlResult = Optional.empty();
        boolean acquired = false;
        try {
            acquired = mlBulkhead.tryAcquire(300, TimeUnit.MILLISECONDS);
            if (acquired) {
                mlResult = mlServiceClient.recommend(
                        prefCategories,
                        prefDepth,
                        prefTech,
                        prefMedia,
                        signalPayloads,
                        seedVector,
                        mlCandidates,
                        limit
                );
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (acquired) {
                mlBulkhead.release();
            }
        }

        if (mlResult.isPresent() && !mlResult.get().items().isEmpty()) {
            MlServiceClient.MlRecommendResult res = mlResult.get();
            List<RecommendedArticleResponse> items = new ArrayList<>();
            for (MlServiceClient.RankedItemResult ranked : res.items()) {
                Article a = candidateMap.get(ranked.articleId());
                if (a == null) continue;
                ArticleMlRepository.ArticleMlProfileRow mlRow = candidateProfiles.get(a.getId());
                items.add(toRecommendedResponse(
                        a,
                        ranked.score(),
                        ranked.reasons(),
                        mlRow != null ? mlRow.readingDepth() : inferDepthFromReadTime(a.getReadTime()),
                        mlRow != null ? mlRow.technicalLevel() : "PRACTITIONER",
                        mlRow != null ? mlRow.mediaFormat() : "BALANCED"
                ));
            }
            return new RecommendationsResponse(items, res.modelVersion(), false, onboardingCompleted);
        }

        List<RecommendedArticleResponse> fallbackItems = fallbackRank(
                candidateMap,
                candidateProfiles,
                prefCategories,
                prefDepth,
                limit
        );
        return new RecommendationsResponse(fallbackItems, "java-fallback-v1", true, onboardingCompleted);
    }

    private float[] computeQuickUserSeedVector(
            List<String> prefCategories,
            List<MlServiceClient.InteractionSignalPayload> signals) {
        if (!mlServiceClient.isEnabled()) {
            return null;
        }
        float[] combined = new float[384];
        boolean hasSignal = false;
        for (MlServiceClient.InteractionSignalPayload sig : signals) {
            if (sig.embedding() == null || sig.embedding().length != 384) continue;
            float w = switch (sig.eventType()) {
                case "READ_COMPLETE", "COMMENT" -> 3.0f;
                case "BOOKMARK", "ASK_EMA" -> 2.5f;
                case "LIKE" -> 2.0f;
                case "CLICK" -> 1.0f;
                case "DISMISS" -> -2.0f;
                default -> 0.0f;
            };
            if (w == 0.0f) continue;
            for (int i = 0; i < 384; i++) {
                combined[i] += w * sig.embedding()[i];
            }
            hasSignal = true;
        }
        if (hasSignal && normalizeInPlace(combined)) {
            return combined;
        }
        if (!prefCategories.isEmpty()) {
            return mlServiceClient.embedQuery("Technology and AI topics: " + String.join(", ", prefCategories))
                    .orElse(null);
        }
        return null;
    }

    private List<RecommendedArticleResponse> fallbackRank(
            Map<Long, Article> candidateMap,
            Map<Long, ArticleMlRepository.ArticleMlProfileRow> profiles,
            List<String> prefCategories,
            String prefDepth,
            int limit) {
        Set<String> prefCatLower = new LinkedHashSet<>();
        for (String c : prefCategories) {
            if (c != null && !c.isBlank()) prefCatLower.add(c.trim().toLowerCase(Locale.ROOT));
        }
        LocalDate today = LocalDate.now();

        record Scored(Article article, double score, List<String> reasons, String depth, String tech, String media) {}
        List<Scored> scored = new ArrayList<>();

        for (Article a : candidateMap.values()) {
            ArticleMlRepository.ArticleMlProfileRow mlRow = profiles.get(a.getId());
            String depth = mlRow != null ? mlRow.readingDepth() : inferDepthFromReadTime(a.getReadTime());
            String tech = mlRow != null ? mlRow.technicalLevel() : "PRACTITIONER";
            String media = mlRow != null ? mlRow.mediaFormat() : "BALANCED";

            List<String> catNames = extractCategoryNames(a);
            List<String> matchedCats = catNames.stream()
                    .filter(c -> prefCatLower.contains(c.toLowerCase(Locale.ROOT)))
                    .toList();

            double catScore = prefCatLower.isEmpty()
                    ? 0.5
                    : Math.min(1.0, (double) matchedCats.size() / Math.max(1, Math.min(prefCatLower.size(), Math.max(1, catNames.size()))));
            double depthScore = "ANY".equals(prefDepth) ? 0.75 : (prefDepth.equals(depth) ? 1.0 : 0.35);

            long ageDays = a.getDate() != null ? Math.max(0L, ChronoUnit.DAYS.between(a.getDate(), today)) : 7L;
            double recency = Math.exp(-ageDays / 14.0);
            long views = a.getViews() != null ? Math.max(0L, a.getViews()) : 0L;
            double popularity = Math.min(1.0, Math.log1p(views) / Math.log1p(1000));

            double total = 0.45 * catScore + 0.20 * depthScore + 0.25 * recency + 0.10 * popularity;

            List<String> reasons = new ArrayList<>();
            if (!matchedCats.isEmpty()) {
                reasons.add("Matches your interest in " + String.join(", ", matchedCats.subList(0, Math.min(2, matchedCats.size()))));
            }
            if (!"ANY".equals(prefDepth) && prefDepth.equals(depth)) {
                reasons.add("Fits your " + prefDepth.replace('_', ' ').toLowerCase(Locale.ROOT) + " depth");
            }
            if (reasons.isEmpty()) {
                reasons.add(recency >= 0.8 ? "Fresh story in Nexora" : "Popular across Nexora");
            }
            scored.add(new Scored(a, Math.round(total * 1_000_000.0) / 1_000_000.0, reasons, depth, tech, media));
        }

        return scored.stream()
                .sorted(Comparator.comparingDouble(Scored::score).reversed())
                .limit(limit)
                .map(s -> toRecommendedResponse(s.article(), s.score(), s.reasons(), s.depth(), s.tech(), s.media()))
                .toList();
    }

    private RecommendedArticleResponse toRecommendedResponse(
            Article a,
            double score,
            List<String> reasons,
            String readingDepth,
            String technicalLevel,
            String mediaFormat) {
        return new RecommendedArticleResponse(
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
                extractCategoryNames(a),
                score,
                reasons,
                readingDepth,
                technicalLevel,
                mediaFormat
        );
    }

    private ReaderUser requireReaderUser(String username) {
        if (username == null || username.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unauthorized");
        }
        return readerUserRepository.findByUsernameNormalized(username.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Reader account not found"));
    }

    private static List<String> extractCategoryNames(Article a) {
        if (a.getCategories() == null) return List.of();
        return a.getCategories().stream()
                .map(Category::getName)
                .filter(name -> name != null && !name.isBlank())
                .distinct()
                .toList();
    }

    private static String inferDepthFromReadTime(String readTime) {
        if (readTime != null) {
            Matcher m = READ_TIME_DIGITS.matcher(readTime);
            if (m.find()) {
                int mins = Integer.parseInt(m.group(1));
                if (mins <= 3) return "QUICK_BRIEF";
                if (mins <= 7) return "STANDARD";
                return "DEEP_DIVE";
            }
        }
        return "STANDARD";
    }

    private static boolean normalizeInPlace(float[] vec) {
        double sumSq = 0.0;
        for (float v : vec) {
            sumSq += (double) v * v;
        }
        double norm = Math.sqrt(sumSq);
        if (norm < 1e-8) {
            return false;
        }
        for (int i = 0; i < vec.length; i++) {
            vec[i] = (float) (vec[i] / norm);
        }
        return true;
    }
}
