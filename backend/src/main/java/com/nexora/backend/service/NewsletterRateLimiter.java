package com.nexora.backend.service;

import com.nexora.backend.exception.RateLimitExceededException;
import com.nexora.backend.security.SecurityStateStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Bounded per-IP rate limiter for public newsletter follow and unsubscribe endpoints,
 * persisted via SecurityStateStore when available.
 */
@Component
public class NewsletterRateLimiter {

    public static final int MAX_SUBSCRIBE_PER_MINUTE = 5;
    public static final int MAX_SUBSCRIBE_PER_HOUR = 15;
    public static final int MAX_UNSUB_PER_MINUTE = 20;

    private static final long MINUTE_MS = 60_000L;
    private static final long HOUR_MS = 60 * 60_000L;
    private static final int MAX_TRACKED_CLIENTS = 10_000;
    private static final int CLEANUP_EVERY_N_CALLS = 100;

    private final ConcurrentHashMap<String, Deque<Long>> subscribeIpMinute = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Deque<Long>> unsubscribeIpMinute = new ConcurrentHashMap<>();
    private final AtomicInteger cleanupCounter = new AtomicInteger(0);
    private final SecurityStateStore stateStore;

    public NewsletterRateLimiter() {
        this.stateStore = null;
    }

    @Autowired
    public NewsletterRateLimiter(ObjectProvider<SecurityStateStore> stateStoreProvider) {
        this.stateStore = stateStoreProvider != null ? stateStoreProvider.getIfAvailable() : null;
    }

    public void checkSubscribeAllowed(String clientIp) {
        String key = normalize(clientIp);
        long now = System.currentTimeMillis();
        checkWindow(
                subscribeIpMinute,
                key,
                MAX_SUBSCRIBE_PER_MINUTE,
                MINUTE_MS,
                now,
                "Too many follow requests. Please wait a minute and try again."
        );
        if (stateStore != null) {
            Boolean minAllowed = stateStore.tryIncrementWindow("nl_min:" + key, MINUTE_MS, MAX_SUBSCRIBE_PER_MINUTE, now);
            if (Boolean.FALSE.equals(minAllowed)) {
                throw new RateLimitExceededException("Too many follow requests. Please wait a minute and try again.");
            }
            Boolean hrAllowed = stateStore.tryIncrementWindow("nl_hr:" + key, HOUR_MS, MAX_SUBSCRIBE_PER_HOUR, now);
            if (Boolean.FALSE.equals(hrAllowed)) {
                throw new RateLimitExceededException("Too many follow requests from this network. Please try again later.");
            }
        }
    }

    public void checkUnsubscribeAllowed(String clientIp) {
        String key = normalize(clientIp);
        long now = System.currentTimeMillis();
        checkWindow(
                unsubscribeIpMinute,
                key,
                MAX_UNSUB_PER_MINUTE,
                MINUTE_MS,
                now,
                "Too many requests. Please try again shortly."
        );
    }

    private void checkWindow(
            ConcurrentHashMap<String, Deque<Long>> store,
            String key,
            int maxAllowed,
            long windowMs,
            long now,
            String errorMessage) {
        long cutoff = now - windowMs;
        if (store.size() >= MAX_TRACKED_CLIENTS && !store.containsKey(key)) {
            evictStale(store, cutoff);
            if (store.size() >= MAX_TRACKED_CLIENTS) {
                throw new RateLimitExceededException(errorMessage);
            }
        }
        Deque<Long> timestamps = store.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst() < cutoff) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= maxAllowed) {
                throw new RateLimitExceededException(errorMessage);
            }
            timestamps.addLast(now);
        }
        if (cleanupCounter.incrementAndGet() % CLEANUP_EVERY_N_CALLS == 0) {
            evictStale(store, cutoff);
        }
    }

    private void evictStale(ConcurrentHashMap<String, Deque<Long>> store, long cutoff) {
        store.entrySet().removeIf(entry -> {
            Deque<Long> timestamps = entry.getValue();
            synchronized (timestamps) {
                while (!timestamps.isEmpty() && timestamps.peekFirst() < cutoff) {
                    timestamps.pollFirst();
                }
                return timestamps.isEmpty();
            }
        });
    }

    private String normalize(String clientIp) {
        return (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
    }
}
