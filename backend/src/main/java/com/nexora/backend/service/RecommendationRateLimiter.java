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
 * Bounded per-user rate limiter protecting the personalized recommendation pipeline
 * (PostgreSQL pgvector queries + Python FastAPI ML ranker) from request flooding.
 */
@Component
public class RecommendationRateLimiter {

    public static final int MAX_REQUESTS_PER_USER_PER_MINUTE = 20;
    private static final long WINDOW_MS = 60_000L;
    private static final int MAX_TRACKED_USERS = 10_000;
    private static final int CLEANUP_EVERY_N_CALLS = 100;

    private final ConcurrentHashMap<String, Deque<Long>> userTimestamps = new ConcurrentHashMap<>();
    private final AtomicInteger callCounter = new AtomicInteger(0);
    private final SecurityStateStore stateStore;

    public RecommendationRateLimiter() {
        this.stateStore = null;
    }

    @Autowired
    public RecommendationRateLimiter(ObjectProvider<SecurityStateStore> stateStoreProvider) {
        this.stateStore = stateStoreProvider != null ? stateStoreProvider.getIfAvailable() : null;
    }

    public void checkAllowed(String userKey) {
        long now = System.currentTimeMillis();
        long cutoff = now - WINDOW_MS;

        if (userTimestamps.size() >= MAX_TRACKED_USERS && !userTimestamps.containsKey(userKey)) {
            evictStaleEntries(cutoff);
            if (userTimestamps.size() >= MAX_TRACKED_USERS) {
                throw new RateLimitExceededException("Recommendations are temporarily busy. Please try again shortly.");
            }
        }

        Deque<Long> timestamps = userTimestamps.computeIfAbsent(userKey, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            pruneOld(timestamps, cutoff);
            if (timestamps.size() >= MAX_REQUESTS_PER_USER_PER_MINUTE) {
                throw new RateLimitExceededException("Too many recommendation refreshes. Please wait a minute.");
            }
            if (stateStore != null) {
                Boolean allowed = stateStore.tryIncrementWindow(
                        "rec_min:" + userKey, WINDOW_MS, MAX_REQUESTS_PER_USER_PER_MINUTE, now);
                if (Boolean.FALSE.equals(allowed)) {
                    throw new RateLimitExceededException("Too many recommendation refreshes. Please wait a minute.");
                }
            }
            timestamps.addLast(now);
        }

        if (callCounter.incrementAndGet() % CLEANUP_EVERY_N_CALLS == 0) {
            evictStaleEntries(cutoff);
        }
    }

    private void pruneOld(Deque<Long> timestamps, long cutoff) {
        while (!timestamps.isEmpty() && timestamps.peekFirst() < cutoff) {
            timestamps.pollFirst();
        }
    }

    private void evictStaleEntries(long cutoff) {
        userTimestamps.entrySet().removeIf(entry -> {
            Deque<Long> timestamps = entry.getValue();
            synchronized (timestamps) {
                pruneOld(timestamps, cutoff);
                return timestamps.isEmpty();
            }
        });
    }
}
