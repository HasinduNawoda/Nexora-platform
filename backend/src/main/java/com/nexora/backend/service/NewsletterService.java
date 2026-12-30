package com.nexora.backend.service;

import com.nexora.backend.dto.NewsletterDashboardResponse;
import com.nexora.backend.dto.NewsletterSettingsRequest;
import com.nexora.backend.dto.NewsletterSubscribersPageResponse;
import com.nexora.backend.dto.NewsletterUserStatusResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import com.nexora.backend.entity.Article;
import com.nexora.backend.entity.ArticleStatus;
import com.nexora.backend.entity.NewsletterCampaign;
import com.nexora.backend.entity.NewsletterSentArticle;
import com.nexora.backend.entity.NewsletterSettings;
import com.nexora.backend.entity.NewsletterSubscriber;
import com.nexora.backend.entity.ReaderUser;
import com.nexora.backend.repository.ArticleRepository;
import com.nexora.backend.repository.NewsletterCampaignRepository;
import com.nexora.backend.repository.NewsletterSentArticleRepository;
import com.nexora.backend.repository.NewsletterSettingsRepository;
import com.nexora.backend.repository.NewsletterSubscriberRepository;
import com.nexora.backend.repository.ReaderUserRepository;
import com.nexora.backend.security.SecurityRoles;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.regex.Pattern;

@Service
public class NewsletterService {

    private static final Logger log = LoggerFactory.getLogger(NewsletterService.class);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Pattern HEX_TOKEN = Pattern.compile("^[a-fA-F0-9]{32,64}$");
    private static final int MAX_DIGEST_ARTICLES = 20;
    private static final long EMAIL_SEND_PACE_MS = 120L;
    private static final DateTimeFormatter SUBJECT_DATE_FORMAT =
            DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH);

    private final NewsletterSubscriberRepository subscriberRepository;
    private final NewsletterSettingsRepository settingsRepository;
    private final NewsletterCampaignRepository campaignRepository;
    private final NewsletterSentArticleRepository sentArticleRepository;
    private final ArticleRepository articleRepository;
    private final ReaderUserRepository readerUserRepository;
    private final GmailService gmailService;
    private final NewsletterEmailBuilder emailBuilder;
    private final NewsletterRateLimiter rateLimiter;
    private final LoginSecurityService loginSecurityService;

    private final Semaphore sendLock = new Semaphore(1);
    private final ExecutorService mailExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "nexora-newsletter-sender");
        t.setDaemon(true);
        return t;
    });

    @Autowired
    public NewsletterService(
            NewsletterSubscriberRepository subscriberRepository,
            NewsletterSettingsRepository settingsRepository,
            NewsletterCampaignRepository campaignRepository,
            NewsletterSentArticleRepository sentArticleRepository,
            ArticleRepository articleRepository,
            ReaderUserRepository readerUserRepository,
            GmailService gmailService,
            NewsletterEmailBuilder emailBuilder,
            NewsletterRateLimiter rateLimiter,
            LoginSecurityService loginSecurityService) {
        this.subscriberRepository = subscriberRepository;
        this.settingsRepository = settingsRepository;
        this.campaignRepository = campaignRepository;
        this.sentArticleRepository = sentArticleRepository;
        this.articleRepository = articleRepository;
        this.readerUserRepository = readerUserRepository;
        this.gmailService = gmailService;
        this.emailBuilder = emailBuilder;
        this.rateLimiter = rateLimiter;
        this.loginSecurityService = loginSecurityService;
    }

    @PreDestroy
    public void shutdownExecutor() {
        mailExecutor.shutdownNow();
    }

    // ─── Public Subscribe / Unsubscribe ──────────────────────────────────────

    @Transactional
    public void subscribePublic(
            String rawEmail,
            String honeypotWebsite,
            String clientIp,
            String userAgent,
            Authentication auth) {
        rateLimiter.checkSubscribeAllowed(clientIp);

        if (honeypotWebsite != null && !honeypotWebsite.isBlank()) {
            loginSecurityService.recordHoneypotTrigger(
                    clientIp,
                    "FORM_FIELD_TRAP",
                    "/api/newsletter/subscribe",
                    userAgent,
                    rawEmail
            );
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Subscription failed");
        }

        String trimmedEmail = rawEmail != null ? rawEmail.trim() : "";
        String normalizedEmail = trimmedEmail.toLowerCase(Locale.ROOT);
        if (normalizedEmail.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email address is required");
        }

        NewsletterSubscriber subscriber = subscriberRepository.findByEmailNormalized(normalizedEmail)
                .orElseGet(() -> createNewSubscriber(trimmedEmail, normalizedEmail, "FOLLOW_MODAL"));

        subscriber.setEmail(trimmedEmail);
        subscriber.setSubscribed(true);
        subscriber.setSubscribedAt(Instant.now());
        subscriber.setUnsubscribedAt(null);

        // Only link an authenticated reader if their registered profile already owns this same email.
        if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
            boolean isUser = auth.getAuthorities().stream()
                    .anyMatch(a -> SecurityRoles.ROLE_USER.equals(a.getAuthority()));
            if (isUser && subscriber.getReaderUser() == null) {
                readerUserRepository.findByUsernameNormalized(auth.getName().trim().toLowerCase(Locale.ROOT))
                        .ifPresent(reader -> {
                            if (reader.getEmail() != null
                                    && reader.getEmail().trim().equalsIgnoreCase(normalizedEmail)) {
                                subscriber.setReaderUser(reader);
                            }
                        });
            }
        }

        subscriberRepository.save(subscriber);
    }

    @Transactional
    public boolean unsubscribeByToken(String rawToken, String clientIp) {
        rateLimiter.checkUnsubscribeAllowed(clientIp);
        if (rawToken == null || !HEX_TOKEN.matcher(rawToken.trim()).matches()) {
            return false;
        }
        Optional<NewsletterSubscriber> found = subscriberRepository.findByUnsubscribeToken(rawToken.trim());
        if (found.isEmpty()) {
            return false;
        }
        NewsletterSubscriber subscriber = found.get();
        if (subscriber.isSubscribed()) {
            subscriber.setSubscribed(false);
            subscriber.setUnsubscribedAt(Instant.now());
            subscriberRepository.save(subscriber);
        }
        return true;
    }

    // ─── Registration / Profile / Settings Sync (Duplicate-Safe) ─────────────

    @Transactional
    public void syncSubscriberOnRegistration(ReaderUser savedUser, boolean newsletterOptIn) {
        if (savedUser == null || savedUser.getEmail() == null || savedUser.getEmail().isBlank()) {
            return;
        }
        String trimmedEmail = savedUser.getEmail().trim();
        String normalizedEmail = trimmedEmail.toLowerCase(Locale.ROOT);

        Optional<NewsletterSubscriber> existingOpt = subscriberRepository.findByEmailNormalized(normalizedEmail);
        if (existingOpt.isPresent()) {
            NewsletterSubscriber existing = existingOpt.get();
            existing.setEmail(trimmedEmail);
            existing.setReaderUser(savedUser);
            existing.setSource("REGISTRATION");
            existing.setSubscribed(newsletterOptIn);
            if (newsletterOptIn) {
                existing.setSubscribedAt(Instant.now());
                existing.setUnsubscribedAt(null);
            } else {
                existing.setUnsubscribedAt(Instant.now());
            }
            subscriberRepository.save(existing);
            return;
        }

        if (newsletterOptIn) {
            NewsletterSubscriber created = createNewSubscriber(trimmedEmail, normalizedEmail, "REGISTRATION");
            created.setReaderUser(savedUser);
            created.setSubscribed(true);
            subscriberRepository.save(created);
        }
    }

    @Transactional
    public void syncSubscriberOnProfileEmailChange(ReaderUser user, String previousEmail, String newEmail) {
        if (user == null || user.getId() == null) {
            return;
        }
        String prevNorm = previousEmail != null ? previousEmail.trim().toLowerCase(Locale.ROOT) : "";
        String newNorm = newEmail != null ? newEmail.trim().toLowerCase(Locale.ROOT) : "";
        if (prevNorm.equals(newNorm)) {
            return;
        }

        Optional<NewsletterSubscriber> linkedOpt =
                subscriberRepository.findFirstByReaderUserIdOrderByUpdatedAtDesc(user.getId());
        boolean wasSubscribed = linkedOpt.map(NewsletterSubscriber::isSubscribed).orElse(false);

        if (linkedOpt.isPresent()) {
            NewsletterSubscriber oldRow = linkedOpt.get();
            oldRow.setReaderUser(null);
            if (newNorm.isEmpty()) {
                oldRow.setSubscribed(false);
                oldRow.setUnsubscribedAt(Instant.now());
            }
            subscriberRepository.save(oldRow);
        }

        if (!newNorm.isEmpty()) {
            Optional<NewsletterSubscriber> targetOpt = subscriberRepository.findByEmailNormalized(newNorm);
            if (targetOpt.isPresent()) {
                NewsletterSubscriber target = targetOpt.get();
                target.setEmail(newEmail.trim());
                target.setReaderUser(user);
                if (wasSubscribed && !target.isSubscribed()) {
                    target.setSubscribed(true);
                    target.setSubscribedAt(Instant.now());
                    target.setUnsubscribedAt(null);
                }
                subscriberRepository.save(target);
            } else if (wasSubscribed) {
                NewsletterSubscriber created = createNewSubscriber(newEmail.trim(), newNorm, "SETTINGS");
                created.setReaderUser(user);
                created.setSubscribed(true);
                subscriberRepository.save(created);
            }
        }
    }

    @Transactional
    public void deleteSubscriberForReader(Long readerUserId) {
        if (readerUserId != null) {
            subscriberRepository.deleteByReaderUserId(readerUserId);
        }
    }

    @Transactional(readOnly = true)
    public boolean isReaderSubscribed(ReaderUser reader) {
        if (reader == null) {
            return false;
        }
        Optional<NewsletterSubscriber> byUser = reader.getId() != null
                ? subscriberRepository.findFirstByReaderUserIdOrderByUpdatedAtDesc(reader.getId())
                : Optional.empty();
        if (byUser.isPresent()) {
            return byUser.get().isSubscribed();
        }
        if (reader.getEmail() != null && !reader.getEmail().isBlank()) {
            return subscriberRepository.findByEmailNormalized(reader.getEmail().trim().toLowerCase(Locale.ROOT))
                    .map(NewsletterSubscriber::isSubscribed)
                    .orElse(false);
        }
        return false;
    }

    @Transactional(readOnly = true)
    public NewsletterUserStatusResponse getReaderStatus(String username) {
        ReaderUser reader = requireReader(username);
        String email = reader.getEmail();
        boolean hasEmail = email != null && !email.isBlank();
        return new NewsletterUserStatusResponse(isReaderSubscribed(reader), email, hasEmail);
    }

    @Transactional
    public NewsletterUserStatusResponse updateReaderPreference(String username, boolean subscribed) {
        ReaderUser reader = requireReader(username);
        String email = reader.getEmail();
        if (email == null || email.isBlank()) {
            if (subscribed) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Please add an email address in Profile settings before enabling email updates."
                );
            }
            return new NewsletterUserStatusResponse(false, null, false);
        }

        String trimmed = email.trim();
        String norm = trimmed.toLowerCase(Locale.ROOT);
        NewsletterSubscriber subscriber = subscriberRepository.findByEmailNormalized(norm)
                .orElseGet(() -> createNewSubscriber(trimmed, norm, "SETTINGS"));
        subscriber.setEmail(trimmed);
        subscriber.setReaderUser(reader);
        subscriber.setSubscribed(subscribed);
        if (subscribed) {
            subscriber.setSubscribedAt(Instant.now());
            subscriber.setUnsubscribedAt(null);
        } else {
            subscriber.setUnsubscribedAt(Instant.now());
        }
        subscriberRepository.save(subscriber);

        return new NewsletterUserStatusResponse(subscribed, trimmed, true);
    }

    // ─── Admin Studio & Automation Pipeline ──────────────────────────────────

    @Transactional
    public NewsletterDashboardResponse getAdminDashboard() {
        NewsletterSettings settings = getOrCreateSettings();
        Set<Long> sentIds = new HashSet<>(sentArticleRepository.findAllSentArticleIds());

        List<Article> queued = articleRepository
                .findByStatusAndDateGreaterThanEqualOrderByDateDescIdDesc(
                        ArticleStatus.PUBLISHED, settings.getAutoBaselineDate())
                .stream()
                .filter(a -> !sentIds.contains(a.getId()))
                .limit(MAX_DIGEST_ARTICLES)
                .toList();

        List<Article> recentPublished = articleRepository
                .findTop20ByStatusOrderByDateDescIdDesc(ArticleStatus.PUBLISHED);

        var gmailStatus = gmailService.getStatus();
        long activeSubscribers = subscriberRepository.countBySubscribedTrue();
        List<NewsletterDashboardResponse.CampaignDto> campaigns = campaignRepository
                .findTop20ByOrderBySentAtDesc()
                .stream()
                .map(c -> new NewsletterDashboardResponse.CampaignDto(
                        c.getId(),
                        c.getSubject(),
                        c.getMode(),
                        c.getArticleCount(),
                        c.getRecipientCount(),
                        c.getSentCount(),
                        c.getFailedCount(),
                        c.getStatus(),
                        c.getErrorSummary(),
                        c.getSentAt() != null ? c.getSentAt().toString() : null
                ))
                .toList();

        ZoneId zone = resolveZone(settings.getAutoSendTimezone());
        String defaultSubject = buildDefaultSubject(ZonedDateTime.now(zone).toLocalDate());

        return new NewsletterDashboardResponse(
                gmailStatus.isConnected(),
                gmailStatus.getEmail(),
                activeSubscribers,
                new NewsletterDashboardResponse.SettingsDto(
                        settings.isAutoSendEnabled(),
                        settings.getAutoSendHour(),
                        settings.getAutoSendMinute(),
                        settings.getAutoSendTimezone(),
                        settings.getAutoBaselineDate().toString(),
                        settings.getLastAutoAttemptDate() != null ? settings.getLastAutoAttemptDate().toString() : null
                ),
                queued.stream().map(a -> toDigestItem(a, sentIds.contains(a.getId()))).toList(),
                recentPublished.stream().map(a -> toDigestItem(a, sentIds.contains(a.getId()))).toList(),
                campaigns,
                defaultSubject
        );
    }

    @Transactional
    public NewsletterDashboardResponse.SettingsDto updateSettings(NewsletterSettingsRequest req) {
        NewsletterSettings settings = getOrCreateSettings();
        settings.setAutoSendEnabled(req.isAutoSendEnabled());
        settings.setAutoSendHour(req.getAutoSendHour());
        settings.setAutoSendMinute(req.getAutoSendMinute());
        ZoneId validatedZone = resolveZone(req.getAutoSendTimezone());
        settings.setAutoSendTimezone(validatedZone.getId());
        NewsletterSettings saved = settingsRepository.save(settings);

        return new NewsletterDashboardResponse.SettingsDto(
                saved.isAutoSendEnabled(),
                saved.getAutoSendHour(),
                saved.getAutoSendMinute(),
                saved.getAutoSendTimezone(),
                saved.getAutoBaselineDate().toString(),
                saved.getLastAutoAttemptDate() != null ? saved.getLastAutoAttemptDate().toString() : null
        );
    }

    @Transactional(readOnly = true)
    public NewsletterEmailBuilder.RenderedEmail previewDigest(
            List<Long> orderedArticleIds,
            String leadSummary,
            String rawSubject) {
        List<Article> articles = resolveOrderedPublishedArticles(orderedArticleIds);
        if (articles.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select at least one published article.");
        }
        NewsletterSettings settings = settingsRepository.findById(NewsletterSettings.SINGLE_ROW_ID).orElse(null);
        ZoneId zone = resolveZone(settings != null ? settings.getAutoSendTimezone() : "Asia/Colombo");
        String subject = (rawSubject != null && !rawSubject.isBlank())
                ? rawSubject.trim()
                : buildDefaultSubject(ZonedDateTime.now(zone).toLocalDate());
        String summary = resolveLeadSummary(articles.get(0), leadSummary);
        return emailBuilder.build(subject, articles, summary, "preview-token");
    }

    public NewsletterDashboardResponse.CampaignDto sendManualDigest(
            List<Long> orderedArticleIds,
            String leadSummary,
            String rawSubject) {
        List<Article> articles = resolveOrderedPublishedArticles(orderedArticleIds);
        if (articles.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select at least one published article to send.");
        }
        NewsletterSettings settings = getOrCreateSettings();
        ZoneId zone = resolveZone(settings.getAutoSendTimezone());
        String subject = (rawSubject != null && !rawSubject.isBlank())
                ? rawSubject.trim()
                : buildDefaultSubject(ZonedDateTime.now(zone).toLocalDate());
        String effectiveSummary = resolveLeadSummary(articles.get(0), leadSummary);
        return triggerCampaignDelivery(articles, effectiveSummary, subject, "MANUAL");
    }

    @Scheduled(fixedDelay = 60_000L, initialDelay = 30_000L)
    public void runAutomatedDailyDigestIfDue() {
        try {
            NewsletterSettings settings = settingsRepository.findById(NewsletterSettings.SINGLE_ROW_ID).orElse(null);
            if (settings == null || !settings.isAutoSendEnabled()) {
                return;
            }
            if (!gmailService.isConnected()) {
                return;
            }

            ZoneId zone = resolveZone(settings.getAutoSendTimezone());
            ZonedDateTime nowInZone = ZonedDateTime.now(zone);
            LocalDate today = nowInZone.toLocalDate();
            if (today.equals(settings.getLastAutoAttemptDate())) {
                return;
            }

            LocalTime targetTime = LocalTime.of(
                    Math.max(0, Math.min(23, settings.getAutoSendHour())),
                    Math.max(0, Math.min(59, settings.getAutoSendMinute()))
            );
            if (nowInZone.toLocalTime().isBefore(targetTime)) {
                return;
            }

            Set<Long> sentIds = new HashSet<>(sentArticleRepository.findAllSentArticleIds());
            List<Article> pending = articleRepository
                    .findByStatusAndDateGreaterThanEqualOrderByDateDescIdDesc(
                            ArticleStatus.PUBLISHED, settings.getAutoBaselineDate())
                    .stream()
                    .filter(a -> !sentIds.contains(a.getId()))
                    .limit(MAX_DIGEST_ARTICLES)
                    .toList();

            if (pending.isEmpty()) {
                return;
            }

            if (subscriberRepository.countBySubscribedTrue() == 0) {
                return;
            }

            settings.setLastAutoAttemptDate(today);
            settingsRepository.save(settings);

            String subject = buildDefaultSubject(today);
            // In automated mode, use the #1 (last-published best) article's excerpt as the lead summary.
            String autoLeadSummary = resolveLeadSummary(pending.get(0), null);
            triggerCampaignDelivery(pending, autoLeadSummary, subject, "AUTO");
            log.info("[NEWSLETTER AUTO] Started automated daily digest '{}' with {} article(s).", subject, pending.size());
        } catch (Exception e) {
            log.warn("Automated newsletter scheduler check failed: {}", e.getMessage());
        }
    }

    private NewsletterDashboardResponse.CampaignDto triggerCampaignDelivery(
            List<Article> articles,
            String leadSummary,
            String subject,
            String mode) {
        if (!gmailService.isConnected()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Gmail is not connected. Connect Gmail in Admin News Feed first."
            );
        }

        List<NewsletterSubscriber> recipients = subscriberRepository.findBySubscribedTrue();
        if (recipients.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "There are no active subscribers to send updates to yet."
            );
        }

        if (!sendLock.tryAcquire()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Another newsletter send is already in progress. Please wait a moment."
            );
        }

        NewsletterCampaign savedCampaign;
        try {
            NewsletterCampaign campaign = new NewsletterCampaign();
            campaign.setSubject(subject);
            campaign.setLeadSummary(leadSummary);
            campaign.setMode(mode);
            campaign.setArticleCount(articles.size());
            campaign.setRecipientCount(recipients.size());
            campaign.setSentCount(0);
            campaign.setFailedCount(0);
            campaign.setStatus("SENDING");
            savedCampaign = campaignRepository.save(campaign);

            for (Article article : articles) {
                if (article.getId() != null && !sentArticleRepository.existsByArticleId(article.getId())) {
                    sentArticleRepository.save(new NewsletterSentArticle(article.getId(), savedCampaign.getId()));
                }
            }

            List<Article> detachedArticles = new ArrayList<>(articles);
            Long campaignId = savedCampaign.getId();
            mailExecutor.submit(() -> deliverBatchAsync(campaignId, subject, detachedArticles, leadSummary, recipients));
        } catch (RuntimeException ex) {
            sendLock.release();
            throw ex;
        }

        return new NewsletterDashboardResponse.CampaignDto(
                savedCampaign.getId(),
                savedCampaign.getSubject(),
                savedCampaign.getMode(),
                savedCampaign.getArticleCount(),
                savedCampaign.getRecipientCount(),
                savedCampaign.getSentCount(),
                savedCampaign.getFailedCount(),
                savedCampaign.getStatus(),
                savedCampaign.getErrorSummary(),
                savedCampaign.getSentAt() != null ? savedCampaign.getSentAt().toString() : null
        );
    }

    private void deliverBatchAsync(
            Long campaignId,
            String subject,
            List<Article> articles,
            String leadSummary,
            List<NewsletterSubscriber> recipients) {
        int sent = 0;
        int failed = 0;
        String firstError = null;
        try {
            for (NewsletterSubscriber sub : recipients) {
                try {
                    NewsletterEmailBuilder.RenderedEmail rendered = emailBuilder.build(
                            subject, articles, leadSummary, sub.getUnsubscribeToken());
                    gmailService.sendHtmlEmail(
                            sub.getEmail(),
                            rendered.subject(),
                            rendered.htmlBody(),
                            rendered.plainTextBody(),
                            rendered.unsubscribeUrl()
                    );
                    sent++;
                } catch (Exception ex) {
                    failed++;
                    if (firstError == null && ex.getMessage() != null) {
                        firstError = ex.getMessage().length() > 400 ? ex.getMessage().substring(0, 400) : ex.getMessage();
                    }
                    log.warn("Failed sending newsletter email to subscriberId={}: {}", sub.getId(), ex.getMessage());
                }
                if (EMAIL_SEND_PACE_MS > 0) {
                    try {
                        Thread.sleep(EMAIL_SEND_PACE_MS);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }

            final int finalSent = sent;
            final int finalFailed = failed;
            final String finalError = firstError;
            campaignRepository.findById(campaignId).ifPresent(c -> {
                c.setSentCount(finalSent);
                c.setFailedCount(finalFailed);
                if (finalFailed == 0) {
                    c.setStatus("SENT");
                } else if (finalSent > 0) {
                    c.setStatus("PARTIAL");
                } else {
                    c.setStatus("FAILED");
                }
                c.setErrorSummary(finalError);
                campaignRepository.save(c);
            });
        } finally {
            sendLock.release();
        }
    }

    // ─── Helpers ─────────────────────────────────────────────────────────────

    List<Article> resolveOrderedPublishedArticles(List<Long> orderedArticleIds) {
        if (orderedArticleIds == null || orderedArticleIds.isEmpty()) {
            return List.of();
        }
        List<Long> cleanIds = orderedArticleIds.stream()
                .filter(Objects::nonNull)
                .filter(id -> id > 0)
                .distinct()
                .limit(MAX_DIGEST_ARTICLES)
                .toList();
        if (cleanIds.isEmpty()) {
            return List.of();
        }
        Map<Long, Article> publishedById = new LinkedHashMap<>();
        for (Article a : articleRepository.findByIdInAndStatus(cleanIds, ArticleStatus.PUBLISHED)) {
            publishedById.put(a.getId(), a);
        }
        List<Article> ordered = new ArrayList<>();
        for (Long id : cleanIds) {
            Article found = publishedById.get(id);
            if (found != null) {
                ordered.add(found);
            }
        }
        return ordered;
    }

    private String resolveLeadSummary(Article leadArticle, String customSummary) {
        if (customSummary != null && !customSummary.isBlank()) {
            return customSummary.trim();
        }
        if (leadArticle != null && leadArticle.getExcerpt() != null && !leadArticle.getExcerpt().isBlank()) {
            return leadArticle.getExcerpt().trim();
        }
        return "";
    }

    private NewsletterSettings getOrCreateSettings() {
        return settingsRepository.findById(NewsletterSettings.SINGLE_ROW_ID)
                .orElseGet(() -> {
                    NewsletterSettings created = new NewsletterSettings();
                    created.setId(NewsletterSettings.SINGLE_ROW_ID);
                    created.setAutoBaselineDate(LocalDate.now());
                    return settingsRepository.save(created);
                });
    }

    private NewsletterDashboardResponse.DigestArticleItem toDigestItem(Article a, boolean alreadySent) {
        return new NewsletterDashboardResponse.DigestArticleItem(
                a.getId(),
                a.getTitle(),
                a.getSlug(),
                a.getExcerpt(),
                a.getImagePath(),
                a.getDate() != null ? a.getDate().toString() : null,
                alreadySent
        );
    }

    private NewsletterSubscriber createNewSubscriber(String email, String normalizedEmail, String source) {
        NewsletterSubscriber sub = new NewsletterSubscriber();
        sub.setEmail(email);
        sub.setEmailNormalized(normalizedEmail);
        sub.setSource(source);
        sub.setSubscribed(true);
        sub.setUnsubscribeToken(generateUnsubscribeToken());
        return sub;
    }

    private String generateUnsubscribeToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private ReaderUser requireReader(String username) {
        if (username == null || username.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unauthorized");
        }
        return readerUserRepository.findByUsernameNormalized(username.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Reader account not found"));
    }

    private ZoneId resolveZone(String rawZone) {
        if (rawZone != null && !rawZone.isBlank()) {
            try {
                return ZoneId.of(rawZone.trim());
            } catch (DateTimeException ignored) {
            }
        }
        return ZoneId.of("Asia/Colombo");
    }

    private String buildDefaultSubject(LocalDate date) {
        return "Nexora Update — " + date.format(SUBJECT_DATE_FORMAT);
    }

    @Transactional(readOnly = true)
    public NewsletterSubscribersPageResponse listSubscribers(int page, int size, String q) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        Pageable pageable = PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt"));

        String trimmed = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        Page<NewsletterSubscriber> result = trimmed.isEmpty()
                ? subscriberRepository.findAll(pageable)
                : subscriberRepository.findByEmailNormalizedContainingIgnoreCase(trimmed, pageable);

        List<NewsletterSubscribersPageResponse.SubscriberItem> items = result.getContent().stream()
                .map(s -> new NewsletterSubscribersPageResponse.SubscriberItem(
                        s.getId(),
                        s.getEmail(),
                        s.isSubscribed(),
                        s.getSource(),
                        s.getReaderUser() != null ? s.getReaderUser().getUsername() : null,
                        s.getSubscribedAt() != null ? s.getSubscribedAt().toString() : null,
                        s.getUnsubscribedAt() != null ? s.getUnsubscribedAt().toString() : null,
                        s.getCreatedAt() != null ? s.getCreatedAt().toString() : null
                ))
                .toList();

        return new NewsletterSubscribersPageResponse(
                items,
                result.getNumber(),
                result.getTotalPages(),
                result.getTotalElements(),
                subscriberRepository.countBySubscribedTrue()
        );
    }

    @Transactional
    public void removeSubscriber(Long subscriberId) {
        if (subscriberId == null || !subscriberRepository.existsById(subscriberId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Subscriber not found");
        }
        subscriberRepository.deleteById(subscriberId);
    }
}
