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
 * Multi-tier rate limiter (per-IP/min, per-IP/hour, global/min, global/day)
 * protecting the public Ema chat endpoint and Gemini API quota.
 * Uses SecurityStateStore for persistent hourly/daily counters when available.
 */
@Component
public class ChatRateLimiter {

    public static final int MAX_REQUESTS_PER_IP_PER_MINUTE = 8;
    public static final int MAX_REQUESTS_PER_IP_PER_HOUR = 40;
    public static final int MAX_GLOBAL_REQUESTS_PER_MINUTE = 60;
    public static final int MAX_GLOBAL_REQUESTS_PER_DAY = 1500;

    private static final long MINUTE_MS = 60_000L;
    private static final long HOUR_MS = 60 * 60_000L;
    private static final long DAY_MS = 24 * 60 * 60_000L;
    private static final int MAX_TRACKED_CLIENTS = 10_000;
    private static final int CLEANUP_EVERY_N_CALLS = 100;

    private final ConcurrentHashMap<String, Deque<Long>> minuteTimestamps = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Deque<Long>> hourTimestamps = new ConcurrentHashMap<>();
    private final Deque<Long> globalMinuteTimestamps = new ArrayDeque<>();
    private final Deque<Long> globalDayTimestamps = new ArrayDeque<>();
    private final AtomicInteger callCounter = new AtomicInteger(0);
    private final SecurityStateStore stateStore;

    public ChatRateLimiter() {
        this.stateStore = null;
    }

    @Autowired
    public ChatRateLimiter(ObjectProvider<SecurityStateStore> stateStoreProvider) {
        this.stateStore = stateStoreProvider != null ? stateStoreProvider.getIfAvailable() : null;
    }

    public void checkAllowed(String clientKey) {
        long now = System.currentTimeMillis();
        long minuteCutoff = now - MINUTE_MS;
        long hourCutoff = now - HOUR_MS;
        long dayCutoff = now - DAY_MS;

        if (minuteTimestamps.size() >= MAX_TRACKED_CLIENTS && !minuteTimestamps.containsKey(clientKey)) {
            evictStaleEntries(minuteCutoff, hourCutoff);
            if (minuteTimestamps.size() >= MAX_TRACKED_CLIENTS) {
                throw new RateLimitExceededException(
                        "Ema is handling peak traffic right now. Please try again shortly."
                );
            }
        }

        Deque<Long> ipMin = minuteTimestamps.computeIfAbsent(clientKey, k -> new ArrayDeque<>());
        synchronized (ipMin) {
            pruneOld(ipMin, minuteCutoff);
            if (ipMin.size() >= MAX_REQUESTS_PER_IP_PER_MINUTE) {
                throw new RateLimitExceededException(
                        "You are sending messages too quickly. Please wait a minute and try again."
                );
            }
        }

        // Check in-memory global per-minute limit before mutating persistent hourly/daily DB counters.
        synchronized (globalMinuteTimestamps) {
            pruneOld(globalMinuteTimestamps, minuteCutoff);
            if (globalMinuteTimestamps.size() >= MAX_GLOBAL_REQUESTS_PER_MINUTE) {
                throw new RateLimitExceededException(
                        "Ema is very busy right now. Please try again in a moment."
                );
            }
        }

        // Enforce persistent or in-memory per-IP hourly cap
        Boolean dbHourAllowed = stateStore != null
                ? stateStore.tryIncrementWindow("chat_hr:" + clientKey, HOUR_MS, MAX_REQUESTS_PER_IP_PER_HOUR, now)
                : null;
        if (Boolean.FALSE.equals(dbHourAllowed)) {
            throw new RateLimitExceededException(
                    "You have reached the hourly chat limit. Please try again later."
            );
        }
        Deque<Long> ipHour = hourTimestamps.computeIfAbsent(clientKey, k -> new ArrayDeque<>());
        if (dbHourAllowed == null) {
            synchronized (ipHour) {
                pruneOld(ipHour, hourCutoff);
                if (ipHour.size() >= MAX_REQUESTS_PER_IP_PER_HOUR) {
                    throw new RateLimitExceededException(
                            "You have reached the hourly chat limit. Please try again later."
                    );
                }
            }
        }

        // Enforce persistent or in-memory global daily budget cap
        Boolean dbDayAllowed = stateStore != null
                ? stateStore.tryIncrementWindow("chat_day:global", DAY_MS, MAX_GLOBAL_REQUESTS_PER_DAY, now)
                : null;
        if (Boolean.FALSE.equals(dbDayAllowed)) {
            throw new RateLimitExceededException(
                    "Ema has reached today's capacity. Please try again tomorrow."
            );
        }
        synchronized (globalDayTimestamps) {
            if (dbDayAllowed == null) {
                pruneOld(globalDayTimestamps, dayCutoff);
                if (globalDayTimestamps.size() >= MAX_GLOBAL_REQUESTS_PER_DAY) {
                    throw new RateLimitExceededException(
                            "Ema has reached today's capacity. Please try again tomorrow."
                    );
                }
            }
            synchronized (globalMinuteTimestamps) {
                pruneOld(globalMinuteTimestamps, minuteCutoff);
                if (globalMinuteTimestamps.size() >= MAX_GLOBAL_REQUESTS_PER_MINUTE) {
                    throw new RateLimitExceededException(
                            "Ema is very busy right now. Please try again in a moment."
                    );
                }
                globalMinuteTimestamps.addLast(now);
            }
            if (dbDayAllowed == null) {
                globalDayTimestamps.addLast(now);
            }
        }

        synchronized (ipMin) {
            pruneOld(ipMin, minuteCutoff);
            if (ipMin.size() >= MAX_REQUESTS_PER_IP_PER_MINUTE) {
                throw new RateLimitExceededException(
                        "You are sending messages too quickly. Please wait a minute and try again."
                );
            }
            ipMin.addLast(now);
        }

        if (dbHourAllowed == null) {
            synchronized (ipHour) {
                pruneOld(ipHour, hourCutoff);
                ipHour.addLast(now);
            }
        }

        if (callCounter.incrementAndGet() % CLEANUP_EVERY_N_CALLS == 0) {
            evictStaleEntries(minuteCutoff, hourCutoff);
            if (stateStore != null) {
                stateStore.purgeExpired(now);
            }
        }
    }

    private void pruneOld(Deque<Long> timestamps, long cutoff) {
        while (!timestamps.isEmpty() && timestamps.peekFirst() < cutoff) {
            timestamps.pollFirst();
        }
    }

    private void evictStaleEntries(long minuteCutoff, long hourCutoff) {
        minuteTimestamps.entrySet().removeIf(entry -> {
            Deque<Long> timestamps = entry.getValue();
            synchronized (timestamps) {
                pruneOld(timestamps, minuteCutoff);
                return timestamps.isEmpty();
            }
        });
        hourTimestamps.entrySet().removeIf(entry -> {
            Deque<Long> timestamps = entry.getValue();
            synchronized (timestamps) {
                pruneOld(timestamps, hourCutoff);
                return timestamps.isEmpty();
            }
        });
    }
}
