package com.sanchay.los.web.security;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Token bucket per client IP for the login endpoint: 10 attempts burst, refilled at 1 every 6 seconds.
 * Complements the per-account lockout (5 failures, 15 minutes) by slowing password spraying.
 */
@Component
public class LoginRateLimiter {
    private static final double CAPACITY = 10;
    private static final double REFILL_PER_NANO = 1.0 / 6_000_000_000.0;

    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    private static final class Bucket {
        double tokens = CAPACITY;
        long updated = System.nanoTime();
    }

    /** @return true if the attempt may proceed */
    public boolean tryAcquire(String ip) {
        if (buckets.size() > 10_000) {
            buckets.clear();
        }
        Bucket b = buckets.computeIfAbsent(ip == null ? "unknown" : ip, k -> new Bucket());
        synchronized (b) {
            long now = System.nanoTime();
            b.tokens = Math.min(CAPACITY, b.tokens + (now - b.updated) * REFILL_PER_NANO);
            b.updated = now;
            if (b.tokens < 1) {
                return false;
            }
            b.tokens -= 1;
            return true;
        }
    }

    /** Seconds until the next attempt is allowed (for Retry-After). */
    public long retryAfterSeconds() {
        return 6;
    }
}
