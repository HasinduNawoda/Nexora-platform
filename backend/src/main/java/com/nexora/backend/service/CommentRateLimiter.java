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
 * Per-user write rate limiter and per-IP read rate limiter protecting comment endpoints from spam/scrape bursts.
 */
@Component
public class CommentRateLimiter {

    public static final int MAX_COMMENTS_PER_MINUTE = 10;
    public static final int MAX_COMMENT_READS_PER_MINUTE = 60;
    private static final long WINDOW_MS = 60_000L;
    private static final int MAX_TRACKED_USERS = 10_000;
    private static final int CLEANUP_EVERY_N_CALLS = 100;

    private final ConcurrentHashMap<String, Deque<Long>> userTimestamps = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Deque<Long>> readIpTimestamps = new ConcurrentHashMap<>();
    private final AtomicInteger callCounter = new AtomicInteger(0);
    private final SecurityStateStore stateStore;

    public CommentRateLimiter() {
        this.stateStore = null;
    }

    @Autowired
    public CommentRateLimiter(ObjectProvider<SecurityStateStore> stateStoreProvider) {
        this.stateStore = stateStoreProvider != null ? stateStoreProvider.getIfAvailable() : null;
    }

    public void checkAllowed(String userKey) {
        checkWindow(
                userTimestamps,
                "cmt_w:" + userKey,
                userKey,
                MAX_COMMENTS_PER_MINUTE,
                "You are commenting too quickly. Please wait a minute."
        );
    }

    public void checkReadAllowed(String clientIp) {
        checkWindow(
                readIpTimestamps,
                null,
                clientIp,
                MAX_COMMENT_READS_PER_MINUTE,
                "Too many comment requests. Please slow down."
        );
    }

    private void checkWindow(
            ConcurrentHashMap<String, Deque<Long>> store,
            String persistentKey,
            String key,
            int maxAllowed,
            String errorMessage) {
        long now = System.currentTimeMillis();
        long cutoff = now - WINDOW_MS;

        if (store.size() >= MAX_TRACKED_USERS && !store.containsKey(key)) {
            evictStaleEntries(store, cutoff);
            if (store.size() >= MAX_TRACKED_USERS) {
                throw new RateLimitExceededException(errorMessage);
            }
        }

        Deque<Long> timestamps = store.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            pruneOld(timestamps, cutoff);
            if (timestamps.size() >= maxAllowed) {
                throw new RateLimitExceededException(errorMessage);
            }
            if (persistentKey != null && stateStore != null) {
                Boolean allowed = stateStore.tryIncrementWindow(persistentKey, WINDOW_MS, maxAllowed, now);
                if (Boolean.FALSE.equals(allowed)) {
                    throw new RateLimitExceededException(errorMessage);
                }
            }
            timestamps.addLast(now);
        }

        if (callCounter.incrementAndGet() % CLEANUP_EVERY_N_CALLS == 0) {
            evictStaleEntries(store, cutoff);
        }
    }

    private void pruneOld(Deque<Long> timestamps, long cutoff) {
        while (!timestamps.isEmpty() && timestamps.peekFirst() < cutoff) {
            timestamps.pollFirst();
        }
    }

    private void evictStaleEntries(ConcurrentHashMap<String, Deque<Long>> store, long cutoff) {
        store.entrySet().removeIf(entry -> {
            Deque<Long> timestamps = entry.getValue();
            synchronized (timestamps) {
                pruneOld(timestamps, cutoff);
                return timestamps.isEmpty();
            }
        });
    }
}
