package com.nexora.backend.service;

import com.nexora.backend.exception.RateLimitExceededException;
import com.nexora.backend.security.SecurityStateStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Protects authentication and traps automated scanners using:
 * 1. Honeypot quarantine (hidden form field traps & decoy endpoint probes)
 * 2. Sliding-window per-IP login request rate limiting
 * 3. Failed-login lockout per (IP + username) to block credential stuffing / brute force
 * All in-memory structures are strictly bounded to prevent OOM under IP-rotation attacks.
 */
@Service
public class LoginSecurityService {

    private static final Logger log = LoggerFactory.getLogger(LoginSecurityService.class);

    static final int MAX_LOGIN_REQUESTS_PER_MINUTE = 10;
    static final int MAX_REGISTRATIONS_PER_HOUR = 5;
    static final int MAX_FAILED_ATTEMPTS = 5;
    static final int MAX_GLOBAL_FAILED_ATTEMPTS_PER_USER = 20;
    static final long RATE_WINDOW_MS = 60_000L;
    static final long REGISTRATION_WINDOW_MS = 60 * 60_000L;
    static final long LOCKOUT_DURATION_MS = 15 * 60_000L;
    static final long HONEYPOT_BAN_DURATION_MS = 30 * 60_000L;
    static final int MAX_TRACKED_KEYS = 10_000;
    static final int MAX_SECURITY_EVENTS = 200;

    public record SecurityEvent(
            String timestamp,
            String triggerType,
            String clientIp,
            String path,
            String userAgent,
            String attemptedUsername
    ) {
    }

    public record SecuritySummary(
            int activeQuarantinedIps,
            int totalEventsRecorded,
            List<SecurityEvent> recentEvents
    ) {
    }

    private static final class FailedTracker {
        int failures;
        long windowStartMs;
        long lockedUntilMs;
    }

    private final Clock clock;
    private final SecurityStateStore stateStore;
    private final Map<String, Long> quarantinedIps = new LinkedHashMap<>(256, 0.75f, true);
    private final Map<String, Deque<Long>> loginIpWindows = new LinkedHashMap<>(256, 0.75f, true);
    private final Map<String, Deque<Long>> registrationIpWindows = new LinkedHashMap<>(256, 0.75f, true);
    private final Map<String, FailedTracker> failedAttempts = new LinkedHashMap<>(256, 0.75f, true);
    private final Deque<SecurityEvent> recentEvents = new ArrayDeque<>(MAX_SECURITY_EVENTS);

    @Autowired
    public LoginSecurityService(ObjectProvider<SecurityStateStore> stateStoreProvider) {
        this(Clock.systemUTC(), stateStoreProvider != null ? stateStoreProvider.getIfAvailable() : null);
    }

    public LoginSecurityService() {
        this(Clock.systemUTC(), null);
    }

    LoginSecurityService(Clock clock) {
        this(clock, null);
    }

    LoginSecurityService(Clock clock, SecurityStateStore stateStore) {
        this.clock = clock;
        this.stateStore = stateStore;
    }

    /**
     * Checks quarantine, per-IP request rate limit, and failed-login lockout before DB/BCrypt work runs.
     */
    public synchronized void checkLoginAllowed(String clientIp, String username) {
        long now = clock.millis();
        String ip = normalizeKey(clientIp);

        Long banUntil = quarantinedIps.get(ip);
        if (banUntil == null && stateStore != null) {
            banUntil = stateStore.getExpiryIfActive("quarantine:" + ip, now);
            if (banUntil != null) {
                quarantinedIps.put(ip, banUntil);
            }
        }
        if (banUntil != null) {
            if (now < banUntil) {
                throw new RateLimitExceededException("Access temporarily blocked due to suspicious activity.");
            }
            quarantinedIps.remove(ip);
            if (stateStore != null) {
                stateStore.deleteKey("quarantine:" + ip);
            }
        }

        String lockoutKey = buildLockoutKey(ip, username);
        FailedTracker tracker = failedAttempts.get(lockoutKey);
        if (tracker != null && tracker.lockedUntilMs > 0) {
            if (now < tracker.lockedUntilMs) {
                throw new RateLimitExceededException("Too many failed login attempts. Please try again later.");
            }
            failedAttempts.remove(lockoutKey);
        } else if (stateStore != null && stateStore.getExpiryIfActive("lockout:" + lockoutKey, now) != null) {
            throw new RateLimitExceededException("Too many failed login attempts. Please try again later.");
        }

        // Per-(IP, username) lockout only: global username lockouts are avoided so attackers cannot DoS legitimate users from clean IPs.

        evictIfNeeded(loginIpWindows, MAX_TRACKED_KEYS);
        Deque<Long> timestamps = loginIpWindows.computeIfAbsent(ip, k -> new ArrayDeque<>());
        pruneOlderThan(timestamps, now - RATE_WINDOW_MS);
        if (timestamps.size() >= MAX_LOGIN_REQUESTS_PER_MINUTE) {
            throw new RateLimitExceededException("Too many login requests. Please wait a minute and try again.");
        }
        timestamps.addLast(now);
    }

    /**
     * Enforces quarantine and a stricter persistent hourly registration cap per IP to curb bulk account spam.
     */
    public synchronized void checkRegistrationAllowed(String clientIp, String username) {
        checkLoginAllowed(clientIp, username);
        long now = clock.millis();
        String ip = normalizeKey(clientIp);
        if (stateStore != null) {
            Boolean allowed = stateStore.tryIncrementWindow(
                    "reg_hr:" + ip, REGISTRATION_WINDOW_MS, MAX_REGISTRATIONS_PER_HOUR, now);
            if (Boolean.FALSE.equals(allowed)) {
                throw new RateLimitExceededException(
                        "Too many accounts created from this network. Please try again later."
                );
            }
            if (Boolean.TRUE.equals(allowed)) {
                return;
            }
        }
        evictIfNeeded(registrationIpWindows, MAX_TRACKED_KEYS);
        Deque<Long> regTimestamps = registrationIpWindows.computeIfAbsent(ip, k -> new ArrayDeque<>());
        pruneOlderThan(regTimestamps, now - REGISTRATION_WINDOW_MS);
        if (regTimestamps.size() >= MAX_REGISTRATIONS_PER_HOUR) {
            throw new RateLimitExceededException(
                    "Too many accounts created from this network. Please try again later."
            );
        }
        regTimestamps.addLast(now);
    }

    public synchronized void recordFailedAttempt(String clientIp, String username) {
        long now = clock.millis();
        String key = buildLockoutKey(normalizeKey(clientIp), username);
        evictIfNeeded(failedAttempts, MAX_TRACKED_KEYS);

        FailedTracker tracker = failedAttempts.computeIfAbsent(key, k -> {
            FailedTracker created = new FailedTracker();
            created.windowStartMs = now;
            return created;
        });

        if (now - tracker.windowStartMs > LOCKOUT_DURATION_MS) {
            tracker.failures = 0;
            tracker.windowStartMs = now;
            tracker.lockedUntilMs = 0L;
        }

        tracker.failures++;
        if (tracker.failures >= MAX_FAILED_ATTEMPTS) {
            tracker.lockedUntilMs = now + LOCKOUT_DURATION_MS;
            if (stateStore != null) {
                stateStore.putExpiry("lockout:" + key, tracker.lockedUntilMs);
            }
            recordEventInternal("BRUTE_FORCE_LOCKOUT", clientIp, "/api/auth/login", null, username, now);
            log.warn("[SECURITY LOCKOUT] Locked login for ip={} user={}", sanitizeLog(clientIp), sanitizeLog(username));
        }

        String globalKey = buildLockoutKey("GLOBAL", username);
        if (!globalKey.endsWith("|")) {
            evictIfNeeded(failedAttempts, MAX_TRACKED_KEYS);
            FailedTracker globalTracker = failedAttempts.computeIfAbsent(globalKey, k -> {
                FailedTracker created = new FailedTracker();
                created.windowStartMs = now;
                return created;
            });
            if (now - globalTracker.windowStartMs > LOCKOUT_DURATION_MS) {
                globalTracker.failures = 0;
                globalTracker.windowStartMs = now;
                globalTracker.lockedUntilMs = 0L;
            }
            globalTracker.failures++;
            if (globalTracker.failures >= MAX_GLOBAL_FAILED_ATTEMPTS_PER_USER) {
                // Alert admins to distributed credential stuffing without locking out legitimate user IPs.
                globalTracker.failures = 0;
                globalTracker.windowStartMs = now;
                recordEventInternal("DISTRIBUTED_ATTACK_ALERT", clientIp, "/api/auth/login", null, username, now);
                log.warn("[SECURITY ALERT] Distributed failed login attempts for user={} latestIp={}",
                        sanitizeLog(username), sanitizeLog(clientIp));
            }
        }
    }

    public synchronized void recordSuccessfulLogin(String clientIp, String username) {
        String key = buildLockoutKey(normalizeKey(clientIp), username);
        failedAttempts.remove(key);
        failedAttempts.remove(buildLockoutKey("GLOBAL", username));
        if (stateStore != null) {
            stateStore.deleteKey("lockout:" + key);
        }
    }

    /**
     * Records a honeypot hit (form trap or decoy path) and quarantines the source IP without blocking threads.
     */
    public synchronized void recordHoneypotTrigger(
            String clientIp,
            String triggerType,
            String path,
            String userAgent,
            String attemptedUsername) {
        long now = clock.millis();
        String ip = normalizeKey(clientIp);
        long banUntil = now + HONEYPOT_BAN_DURATION_MS;
        evictIfNeeded(quarantinedIps, MAX_TRACKED_KEYS);
        quarantinedIps.put(ip, banUntil);
        if (stateStore != null) {
            stateStore.putExpiry("quarantine:" + ip, banUntil);
        }

        recordEventInternal(triggerType, ip, path, userAgent, attemptedUsername, now);
        log.warn(
                "[SECURITY HONEYPOT] trigger={} ip={} path={} user={} ua={}",
                sanitizeLog(triggerType),
                sanitizeLog(ip),
                sanitizeLog(path),
                sanitizeLog(attemptedUsername),
                sanitizeLog(userAgent)
        );
    }

    public synchronized boolean isQuarantined(String clientIp) {
        long now = clock.millis();
        String ip = normalizeKey(clientIp);
        Long until = quarantinedIps.get(ip);
        if (until == null && stateStore != null) {
            until = stateStore.getExpiryIfActive("quarantine:" + ip, now);
            if (until != null) {
                evictIfNeeded(quarantinedIps, MAX_TRACKED_KEYS);
                quarantinedIps.put(ip, until);
            }
        }
        if (until == null) {
            return false;
        }
        if (now >= until) {
            quarantinedIps.remove(ip);
            if (stateStore != null) {
                stateStore.deleteKey("quarantine:" + ip);
            }
            return false;
        }
        return true;
    }

    public synchronized SecuritySummary getSecuritySummary() {
        long now = clock.millis();
        quarantinedIps.entrySet().removeIf(e -> now >= e.getValue());
        return new SecuritySummary(
                quarantinedIps.size(),
                recentEvents.size(),
                new ArrayList<>(recentEvents)
        );
    }

    private void recordEventInternal(
            String triggerType,
            String clientIp,
            String path,
            String userAgent,
            String attemptedUsername,
            long now) {
        if (recentEvents.size() >= MAX_SECURITY_EVENTS) {
            recentEvents.removeLast();
        }
        recentEvents.addFirst(new SecurityEvent(
                Instant.ofEpochMilli(now).toString(),
                sanitizeField(triggerType, 40),
                sanitizeField(clientIp, 64),
                sanitizeField(path, 120),
                sanitizeField(userAgent, 160),
                sanitizeField(attemptedUsername, 80)
        ));
    }

    private String buildLockoutKey(String ip, String username) {
        String safeUser = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
        if (safeUser.length() > 100) {
            safeUser = safeUser.substring(0, 100);
        }
        return ip + "|" + safeUser;
    }

    private String normalizeKey(String clientIp) {
        return (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
    }

    private void pruneOlderThan(Deque<Long> queue, long cutoff) {
        while (!queue.isEmpty() && queue.peekFirst() < cutoff) {
            queue.removeFirst();
        }
    }

    private <V> void evictIfNeeded(Map<String, V> map, int maxSize) {
        if (map.size() < maxSize) {
            return;
        }
        Iterator<Map.Entry<String, V>> it = map.entrySet().iterator();
        if (it.hasNext()) {
            it.next();
            it.remove();
        }
    }

    private String sanitizeField(String value, int maxLen) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String cleaned = value.replaceAll("[\\r\\n\\t]+", " ").trim();
        return cleaned.length() > maxLen ? cleaned.substring(0, maxLen) : cleaned;
    }

    private String sanitizeLog(String value) {
        String cleaned = sanitizeField(value, 120);
        return cleaned.isEmpty() ? "-" : cleaned;
    }
}
