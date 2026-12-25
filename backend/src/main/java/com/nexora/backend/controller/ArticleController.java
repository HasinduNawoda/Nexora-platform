package com.nexora.backend.controller;

import com.nexora.backend.entity.Article;
import com.nexora.backend.entity.ArticleStatus;
import com.nexora.backend.entity.Category;
import com.nexora.backend.exception.RateLimitExceededException;
import com.nexora.backend.repository.ArticleRepository;
import com.nexora.backend.repository.CategoryRepository;
import com.nexora.backend.security.ArticleContentSanitizer;
import com.nexora.backend.security.ClientIpUtils;
import com.nexora.backend.security.SecurityRoles;
import com.nexora.backend.security.SecurityStateStore;
import com.nexora.backend.service.ArticleIndexingService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/articles")
public class ArticleController {

    private static final int MAX_SEARCH_QUERY_LENGTH = 200;
    private static final int MIN_SEARCH_QUERY_LENGTH = 2;
    private static final int MAX_SEARCH_RESULTS = 25;
    private static final int MAX_SEARCH_PER_MINUTE = 30;
    private static final long SEARCH_WINDOW_MS = 60_000L;
    private static final int MAX_TRACKED_SEARCH_CLIENTS = 10_000;
    private static final Set<String> RESERVED_SLUGS = Set.of("sitemap", "search");
    private static final long VIEW_COOLDOWN_MS = 5 * 60_000L;
    private static final int MAX_TRACKED_VIEWS = 10_000;

    private final ConcurrentHashMap<String, Deque<Long>> searchIpWindows = new ConcurrentHashMap<>();
    private final AtomicInteger searchCleanupCounter = new AtomicInteger(0);

    @Autowired
    private ArticleRepository articleRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired(required = false)
    private ArticleIndexingService articleIndexingService;

    @Autowired(required = false)
    private ArticleContentSanitizer contentSanitizer;

    @Autowired(required = false)
    private SecurityStateStore securityStateStore;

    @Autowired(required = false)
    private DataSource dataSource;

    @Value("${chat.trust-proxy-headers:false}")
    private boolean trustProxyHeaders;

    private volatile Boolean postgresDb = null;

    private final Map<String, Long> recentViews = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > MAX_TRACKED_VIEWS;
        }
    };

    private boolean isAuthenticatedAdmin() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return false;
        }
        return auth.getAuthorities().stream()
                .anyMatch(granted -> SecurityRoles.ROLE_ADMIN.equals(granted.getAuthority()));
    }

    private boolean shouldIncrementView(HttpServletRequest request, String slug) {
        String ip = ClientIpUtils.resolve(request, trustProxyHeaders);
        String key = ip + "|" + slug;
        long now = System.currentTimeMillis();
        if (securityStateStore != null && securityStateStore.getExpiryIfActive("view:" + key, now) != null) {
            return false;
        }
        synchronized (recentViews) {
            Long lastViewed = recentViews.get(key);
            if (lastViewed != null && (now - lastViewed) < VIEW_COOLDOWN_MS) {
                return false;
            }
            recentViews.put(key, now);
        }
        if (securityStateStore != null) {
            securityStateStore.putExpiry("view:" + key, now + VIEW_COOLDOWN_MS);
        }
        return true;
    }

    private String escapeLikeWildcards(String input) {
        return input.replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
    }

    private String sanitizeImagePath(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("/") && !trimmed.startsWith("//")) {
            return trimmed;
        }
        String lower = trimmed.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("https://")) {
            return trimmed;
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Image path must be a relative path or https:// URL");
    }

    // Build a detached copy so summary/view adjustments never dirty Hibernate-managed entities.
    private Article copyArticle(Article src, String contentOverride, Long viewsOverride) {
        Article copy = new Article();
        copy.setId(src.getId());
        copy.setTitle(src.getTitle());
        copy.setSlug(src.getSlug());
        copy.setExcerpt(src.getExcerpt());
        copy.setContent(contentOverride != null ? contentOverride : src.getContent());
        copy.setAuthor(src.getAuthor());
        copy.setDate(src.getDate());
        copy.setReadTime(src.getReadTime());
        copy.setViews(viewsOverride != null ? viewsOverride : src.getViews());
        copy.setCommentCount(src.getCommentCount());
        copy.setFeatured(src.isFeatured());
        copy.setStatus(src.getStatus());
        copy.setImagePath(src.getImagePath());
        copy.setMetaTitle(src.getMetaTitle());
        copy.setMetaDescription(src.getMetaDescription());
        copy.setCategories(src.getCategories() != null ? new ArrayList<>(src.getCategories()) : new ArrayList<>());
        return copy;
    }

    // The frontend only sends {id} placeholders for categories, not full
    // Category objects, so we re-resolve them to the real managed entities
    // here rather than trusting the detached objects Jackson builds. This
    // is also what was causing every article to end up "Uncategorized":
    // the placeholders were never looked up before being saved.
    private List<Category> resolveCategories(List<Category> requested) {
        if (requested == null || requested.isEmpty()) {
            return new ArrayList<>();
        }
        List<Long> ids = requested.stream()
                .map(Category::getId)
                .collect(Collectors.toList());
        return categoryRepository.findAllById(ids);
    }

    @GetMapping("/sitemap")
    public List<Map<String, Object>> getSitemapEntries() {
        return articleRepository.findPublishedSitemapEntries(ArticleStatus.PUBLISHED).stream()
                .map(entry -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("slug", entry.getSlug());
                    item.put("status", ArticleStatus.PUBLISHED.name());
                    item.put("date", entry.getDate() != null ? entry.getDate().toString() : null);
                    return item;
                })
                .toList();
    }

    private void checkSearchAllowed(HttpServletRequest request) {
        String ip = ClientIpUtils.resolve(request, trustProxyHeaders);
        long now = System.currentTimeMillis();
        long cutoff = now - SEARCH_WINDOW_MS;
        if (searchIpWindows.size() >= MAX_TRACKED_SEARCH_CLIENTS && !searchIpWindows.containsKey(ip)) {
            evictStaleSearchWindows(cutoff);
            if (searchIpWindows.size() >= MAX_TRACKED_SEARCH_CLIENTS) {
                throw new RateLimitExceededException("Search is temporarily busy. Please try again shortly.");
            }
        }
        Deque<Long> timestamps = searchIpWindows.computeIfAbsent(ip, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst() < cutoff) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= MAX_SEARCH_PER_MINUTE) {
                throw new RateLimitExceededException("Too many search requests. Please wait a minute and try again.");
            }
            timestamps.addLast(now);
        }
        if (searchCleanupCounter.incrementAndGet() % 100 == 0) {
            evictStaleSearchWindows(cutoff);
        }
    }

    private void evictStaleSearchWindows(long cutoff) {
        searchIpWindows.entrySet().removeIf(entry -> {
            Deque<Long> timestamps = entry.getValue();
            synchronized (timestamps) {
                while (!timestamps.isEmpty() && timestamps.peekFirst() < cutoff) {
                    timestamps.pollFirst();
                }
                return timestamps.isEmpty();
            }
        });
    }

    private boolean isPostgreSql() {
        Boolean cached = postgresDb;
        if (cached != null) {
            return cached;
        }
        if (dataSource == null) {
            postgresDb = false;
            return false;
        }
        try (Connection conn = dataSource.getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            boolean isPg = product != null && product.toLowerCase(Locale.ROOT).contains("postgresql");
            postgresDb = isPg;
            return isPg;
        } catch (Exception e) {
            postgresDb = false;
            return false;
        }
    }

    private String buildTsQuery(String raw) {
        String[] parts = raw.toLowerCase(Locale.ROOT).split("[^a-z0-9]+");
        List<String> tokens = new ArrayList<>();
        for (String part : parts) {
            if (part.length() >= 2 && tokens.size() < 6) {
                tokens.add(part);
            }
        }
        return String.join(" & ", tokens);
    }

    private void validateSlugNotReserved(String slug) {
        if (slug != null && RESERVED_SLUGS.contains(slug.trim().toLowerCase(Locale.ROOT))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Slug '" + slug + "' is reserved");
        }
    }

    @GetMapping("/search")
    public List<Article> searchArticles(@RequestParam String query, HttpServletRequest httpRequest) {
        checkSearchAllowed(httpRequest);
        if (query == null || query.isBlank()) {
            return List.of();
        }
        String trimmed = query.trim();
        if (trimmed.length() < MIN_SEARCH_QUERY_LENGTH) {
            return List.of();
        }
        if (trimmed.length() > MAX_SEARCH_QUERY_LENGTH) {
            trimmed = trimmed.substring(0, MAX_SEARCH_QUERY_LENGTH);
        }
        String escaped = escapeLikeWildcards(trimmed);
        List<Article> results;
        if (isAuthenticatedAdmin()) {
            results = articleRepository.searchAllByQueryEscaped(escaped, PageRequest.of(0, MAX_SEARCH_RESULTS));
        } else {
            String tsQuery = buildTsQuery(trimmed);
            List<Article> ftsResults = null;
            if (!tsQuery.isEmpty() && isPostgreSql()) {
                try {
                    ftsResults = articleRepository.searchPublishedByKeywords(
                            ArticleStatus.PUBLISHED.name(), -1L, tsQuery, MAX_SEARCH_RESULTS);
                } catch (Exception ignored) {
                    ftsResults = null;
                }
            }
            if (ftsResults != null) {
                // On PostgreSQL, an empty tsvector result is authoritative; never degrade to full-table LIKE scans.
                results = ftsResults;
            } else {
                results = articleRepository.searchByStatusAndQuery(
                        ArticleStatus.PUBLISHED, escaped, PageRequest.of(0, MAX_SEARCH_RESULTS));
            }
        }
        return results.stream()
                .map(a -> copyArticle(a, "[]", a.getViews()))
                .toList();
    }

    // GET all articles (public callers always receive PUBLISHED summaries; authenticated admins can fetch full or summary)
    @GetMapping
    public List<Article> getAllArticles(@RequestParam(defaultValue = "false") boolean summary) {
        boolean isAdmin = isAuthenticatedAdmin();
        List<Article> list = isAdmin
                ? articleRepository.findAll()
                : articleRepository.findByStatus(ArticleStatus.PUBLISHED);
        if (isAdmin && !summary) {
            return list;
        }
        return list.stream()
                .map(a -> copyArticle(a, "[]", a.getViews()))
                .toList();
    }

    // GET one article by slug (unpublished drafts are hidden from unauthenticated callers)
    @GetMapping("/{slug}")
    @Transactional
    public ResponseEntity<Article> getArticleBySlug(@PathVariable String slug, HttpServletRequest httpRequest) {
        var found = isAuthenticatedAdmin()
                ? articleRepository.findBySlug(slug)
                : articleRepository.findBySlugAndStatus(slug, ArticleStatus.PUBLISHED);
        return found
                .map(article -> {
                    long currentViews = article.getViews() != null ? article.getViews() : 0L;
                    if (shouldIncrementView(httpRequest, slug)) {
                        articleRepository.incrementViews(article.getId());
                        return ResponseEntity.ok(copyArticle(article, null, currentViews + 1));
                    }
                    return ResponseEntity.ok(article);
                })
                .orElse(ResponseEntity.notFound().build());
    }

    // POST create a new article
    @PostMapping
    public Article createArticle(@Valid @RequestBody Article article) {
        validateSlugNotReserved(article.getSlug());
        article.setId(null);
        article.setViews(0L);
        article.setCommentCount(0L);
        if (contentSanitizer != null) {
            article.setTitle(contentSanitizer.sanitizePlainText(article.getTitle()));
            article.setAuthor(contentSanitizer.sanitizePlainText(article.getAuthor()));
            article.setMetaTitle(contentSanitizer.sanitizePlainText(article.getMetaTitle()));
            article.setMetaDescription(contentSanitizer.sanitizePlainText(article.getMetaDescription()));
            article.setExcerpt(contentSanitizer.sanitizePlainText(article.getExcerpt()));
            article.setContent(contentSanitizer.sanitizeContent(article.getContent()));
        }
        article.setImagePath(sanitizeImagePath(article.getImagePath()));
        article.setCategories(resolveCategories(article.getCategories()));
        Article saved = articleRepository.save(article);
        if (articleIndexingService != null) {
            articleIndexingService.indexArticleAsync(saved);
        }
        return saved;
    }

    // PUT update an existing article
    @PutMapping("/{id}")
    public ResponseEntity<Article> updateArticle(@PathVariable Long id, @Valid @RequestBody Article updatedArticle) {
        validateSlugNotReserved(updatedArticle.getSlug());
        return articleRepository.findById(id)
                .map(article -> {
                    if (contentSanitizer != null) {
                        article.setTitle(contentSanitizer.sanitizePlainText(updatedArticle.getTitle()));
                        article.setAuthor(contentSanitizer.sanitizePlainText(updatedArticle.getAuthor()));
                        article.setMetaTitle(contentSanitizer.sanitizePlainText(updatedArticle.getMetaTitle()));
                        article.setMetaDescription(contentSanitizer.sanitizePlainText(updatedArticle.getMetaDescription()));
                        article.setExcerpt(contentSanitizer.sanitizePlainText(updatedArticle.getExcerpt()));
                        article.setContent(contentSanitizer.sanitizeContent(updatedArticle.getContent()));
                    } else {
                        article.setTitle(updatedArticle.getTitle());
                        article.setAuthor(updatedArticle.getAuthor());
                        article.setMetaTitle(updatedArticle.getMetaTitle());
                        article.setMetaDescription(updatedArticle.getMetaDescription());
                        article.setExcerpt(updatedArticle.getExcerpt());
                        article.setContent(updatedArticle.getContent());
                    }
                    article.setSlug(updatedArticle.getSlug());
                    article.setDate(updatedArticle.getDate());
                    article.setReadTime(updatedArticle.getReadTime());
                    article.setFeatured(updatedArticle.isFeatured());
                    article.setStatus(updatedArticle.getStatus());
                    article.setImagePath(sanitizeImagePath(updatedArticle.getImagePath()));
                    article.setMetaTitle(updatedArticle.getMetaTitle());
                    article.setMetaDescription(updatedArticle.getMetaDescription());
                    article.setCategories(resolveCategories(updatedArticle.getCategories()));
                    Article saved = articleRepository.save(article);
                    if (articleIndexingService != null) {
                        articleIndexingService.indexArticleAsync(saved);
                    }
                    return ResponseEntity.ok(saved);
                })
                .orElse(ResponseEntity.notFound().build());
    }

    // DELETE an article
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteArticle(@PathVariable Long id) {
        if (!articleRepository.existsById(id)) {
            return ResponseEntity.notFound().build();
        }
        articleRepository.deleteById(id);
        return ResponseEntity.noContent().build();
    }
}
