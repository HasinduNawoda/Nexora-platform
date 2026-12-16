package com.nexora.backend.service;

import com.nexora.backend.exception.RateLimitExceededException;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Bounded per-user sliding-window rate limiter protecting interaction telemetry endpoints
 * from event-flooding abuse and database bloat.
 */
@Component
public class UserEventRateLimiter {

    private static final int MAX_EVENTS_PER_USER_PER_MINUTE = 120;
    private static final long WINDOW_MS = 60_000L;
    private static final int MAX_TRACKED_USERS = 10_000;
    private static final int CLEANUP_EVERY_N_CALLS = 100;

    private final ConcurrentHashMap<String, Deque<Long>> userTimestamps = new ConcurrentHashMap<>();
    private final AtomicInteger callCounter = new AtomicInteger(0);

    public void checkAllowed(String userKey) {
        long now = System.currentTimeMillis();
        long cutoff = now - WINDOW_MS;

        if (userTimestamps.size() >= MAX_TRACKED_USERS && !userTimestamps.containsKey(userKey)) {
            evictStaleEntries(cutoff);
            if (userTimestamps.size() >= MAX_TRACKED_USERS) {
                throw new RateLimitExceededException("Too many activity updates. Please slow down.");
            }
        }

        Deque<Long> timestamps = userTimestamps.computeIfAbsent(userKey, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            pruneOld(timestamps, cutoff);
            if (timestamps.size() >= MAX_EVENTS_PER_USER_PER_MINUTE) {
                throw new RateLimitExceededException("Too many activity updates. Please slow down.");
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
