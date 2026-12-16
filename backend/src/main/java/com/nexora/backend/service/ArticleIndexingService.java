package com.nexora.backend.service;

import com.nexora.backend.entity.Article;
import com.nexora.backend.entity.ArticleStatus;
import com.nexora.backend.entity.Category;
import com.nexora.backend.repository.ArticleMlRepository;
import com.nexora.backend.repository.ArticleRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Indexes published articles into pgvector via the Python ML microservice.
 * Uses SHA-256 content hashing for idempotency and a bounded background executor
 * so CMS publishing stays fast and resilient even if the ML service is restarting.
 */
@Service
@Order(20)
public class ArticleIndexingService implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ArticleIndexingService.class);

    private final ArticleRepository articleRepository;
    private final ArticleMlRepository mlRepository;
    private final MlServiceClient mlServiceClient;
    private final ExecutorService executor = new ThreadPoolExecutor(
            1,
            2,
            30L,
            TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(200),
            new ThreadPoolExecutor.DiscardOldestPolicy()
    );

    public ArticleIndexingService(
            ArticleRepository articleRepository,
            ArticleMlRepository mlRepository,
            MlServiceClient mlServiceClient) {
        this.articleRepository = articleRepository;
        this.mlRepository = mlRepository;
        this.mlServiceClient = mlServiceClient;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!mlServiceClient.isEnabled() || !mlRepository.isVectorTableAvailable()) {
            return;
        }
        executor.submit(this::backfillPublishedArticles);
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    public void indexArticleAsync(Article article) {
        if (article == null || article.getStatus() != ArticleStatus.PUBLISHED) {
            return;
        }
        if (!mlServiceClient.isEnabled() || !mlRepository.isVectorTableAvailable()) {
            return;
        }
        executor.submit(() -> indexArticleIfChanged(article));
    }

    public int backfillPublishedArticles() {
        if (!mlServiceClient.isEnabled() || !mlRepository.isVectorTableAvailable()) {
            return 0;
        }
        int indexed = 0;
        List<Article> published = articleRepository.findByStatus(ArticleStatus.PUBLISHED);
        for (Article article : published) {
            if (indexArticleIfChanged(article)) {
                indexed++;
            }
        }
        if (indexed > 0) {
            log.info("Indexed {} published articles into pgvector.", indexed);
        }
        return indexed;
    }

    public boolean indexArticleIfChanged(Article article) {
        if (article == null || article.getId() == null || article.getStatus() != ArticleStatus.PUBLISHED) {
            return false;
        }
        String hash = computeContentHash(article);
        Optional<String> existingHash = mlRepository.findContentHash(article.getId());
        if (existingHash.isPresent() && hash.equals(existingHash.get())) {
            return false;
        }

        Optional<MlServiceClient.EmbedArticleResult> resultOpt = mlServiceClient.embedArticle(article);
        if (resultOpt.isEmpty()) {
            return false;
        }
        MlServiceClient.EmbedArticleResult res = resultOpt.get();
        mlRepository.upsertProfile(
                article.getId(),
                res.embedding(),
                res.readingDepth(),
                res.technicalLevel(),
                res.mediaFormat(),
                res.wordCount(),
                res.estimatedReadMinutes(),
                hash,
                res.modelName()
        );
        return true;
    }

    public static String computeContentHash(Article article) {
        String categories = article.getCategories() == null
                ? ""
                : article.getCategories().stream()
                        .map(Category::getName)
                        .sorted()
                        .collect(Collectors.joining(","));
        String raw = String.join("|",
                nullSafe(article.getTitle()),
                nullSafe(article.getExcerpt()),
                nullSafe(article.getContent()),
                nullSafe(article.getReadTime()),
                categories
        );
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String nullSafe(String s) {
        return s != null ? s : "";
    }
}
