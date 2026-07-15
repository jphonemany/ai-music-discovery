package com.aimusicdiscovery.backend.security;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Simple in-memory fixed-window rate limiter, keyed by an arbitrary string
 * (e.g. client IP). One bucket per key; each bucket resets once its window
 * elapses.
 *
 * Deliberately not distributed (no Redis) - single-instance deployment, same
 * trade-off already made for OAuthStateStore/HttpSession (see
 * docs/security-oauth.md). Buckets for keys that stop sending requests are
 * never actively evicted, which is an acceptable trade-off at this project's
 * traffic scale; a production multi-instance deployment would want a
 * distributed limiter (e.g. Bucket4j + Redis) with proper eviction instead.
 */
public class RateLimiter {

    private final int maxRequestsPerWindow;
    private final Duration window;
    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();

    public RateLimiter(int maxRequestsPerWindow, Duration window) {
        this.maxRequestsPerWindow = maxRequestsPerWindow;
        this.window = window;
    }

    /** Returns true if the request is allowed, false if the key has exceeded its limit for the current window. */
    public boolean tryAcquire(String key) {
        Bucket bucket = buckets.computeIfAbsent(key, k -> new Bucket());
        synchronized (bucket) {
            Instant now = Instant.now();
            if (Duration.between(bucket.windowStart, now).compareTo(window) >= 0) {
                bucket.windowStart = now;
                bucket.count.set(0);
            }
            return bucket.count.incrementAndGet() <= maxRequestsPerWindow;
        }
    }

    private static final class Bucket {
        final AtomicInteger count = new AtomicInteger(0);
        volatile Instant windowStart = Instant.now();
    }
}
