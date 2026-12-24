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
 * Bounded per-user sliding-window rate limiters for sensitive profile actions
 * (password changes, account deletion) and avatar uploads.
 */
@Component
public class UserProfileRateLimiter {

    private static final int MAX_PASSWORD_ATTEMPTS = 5;
    private static final long PASSWORD_WINDOW_MS = 15 * 60_000L;

    private static final int MAX_AVATAR_UPLOADS = 10;
    private static final long AVATAR_WINDOW_MS = 10 * 60_000L;

    private static final int MAX_TRACKED_USERS = 10_000;
    private static final int CLEANUP_EVERY_N_CALLS = 100;

    private final ConcurrentHashMap<String, Deque<Long>> passwordWindows = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Deque<Long>> avatarWindows = new ConcurrentHashMap<>();
    private final AtomicInteger callCounter = new AtomicInteger(0);
    private final SecurityStateStore stateStore;

    public UserProfileRateLimiter() {
        this.stateStore = null;
    }

    @Autowired
    public UserProfileRateLimiter(ObjectProvider<SecurityStateStore> stateStoreProvider) {
        this.stateStore = stateStoreProvider != null ? stateStoreProvider.getIfAvailable() : null;
    }

    public void checkPasswordActionAllowed(String userKey) {
        checkWindow(
                passwordWindows,
                "profile_pw:" + userKey,
                userKey,
                MAX_PASSWORD_ATTEMPTS,
                PASSWORD_WINDOW_MS,
                "Too many password attempts. Please wait a few minutes and try again."
        );
    }

    public void checkAvatarUploadAllowed(String userKey) {
        checkWindow(
                avatarWindows,
                "profile_av:" + userKey,
                userKey,
                MAX_AVATAR_UPLOADS,
                AVATAR_WINDOW_MS,
                "Too many profile image uploads. Please try again shortly."
        );
    }

    private void checkWindow(
            ConcurrentHashMap<String, Deque<Long>> store,
            String persistentKey,
            String userKey,
            int maxAllowed,
            long windowMs,
            String errorMessage) {
        long now = System.currentTimeMillis();
        long cutoff = now - windowMs;

        if (stateStore != null) {
            Boolean allowed = stateStore.tryIncrementWindow(persistentKey, windowMs, maxAllowed, now);
            if (Boolean.FALSE.equals(allowed)) {
                throw new RateLimitExceededException(errorMessage);
            }
            if (Boolean.TRUE.equals(allowed)) {
                return;
            }
        }

        if (store.size() >= MAX_TRACKED_USERS && !store.containsKey(userKey)) {
            evictStaleEntries(store, cutoff);
            if (store.size() >= MAX_TRACKED_USERS) {
                throw new RateLimitExceededException(errorMessage);
            }
        }

        Deque<Long> timestamps = store.computeIfAbsent(userKey, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            pruneOld(timestamps, cutoff);
            if (timestamps.size() >= maxAllowed) {
                throw new RateLimitExceededException(errorMessage);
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
