package com.remotejobplatform.authservice.security;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fixed-window rate limiter trong bộ nhớ (đủ cho 1 instance).
 * Nhiều instance cần Redis — chưa dùng ở giai đoạn này.
 */
public class RateLimiter {

    private record Window(Instant startedAt, int count) {
    }

    private final int limit;
    private final Duration window;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public RateLimiter(int limit, Duration window) {
        this.limit = limit;
        this.window = window;
    }

    /**
     * @return true nếu request được phép; false nếu vượt giới hạn.
     */
    public boolean tryAcquire(String key) {
        Instant now = Instant.now();

        if (windows.size() > 10_000) {
            purgeExpired(now);
        }

        Window current = windows.compute(key, (ignored, existing) -> {
            if (existing == null || existing.startedAt().plus(window).isBefore(now)) {
                return new Window(now, 1);
            }
            return new Window(existing.startedAt(), existing.count() + 1);
        });

        return current.count() <= limit;
    }

    public Duration window() {
        return window;
    }

    private void purgeExpired(Instant now) {
        windows.entrySet().removeIf(entry -> entry.getValue().startedAt().plus(window).isBefore(now));
    }
}
