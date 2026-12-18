package com.krrish.expensetracker.api_gateway.ratelimit;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Thread-safe Token Bucket rate limiter using lazy refill and per-key synchronization.
 *
 * <p>Stores fractional {@code double} tokens so short intervals between requests accumulate cleanly
 * instead of truncating to zero.
 */
public final class TokenBucketRateLimiter implements RateLimiter {

    private static final double NANOS_PER_SECOND = 1_000_000_000.0;

    private static final class Bucket {
        double tokens;
        long lastRefillNanos;

        Bucket(double initialTokens, long nowNanos) {
            this.tokens = initialTokens;
            this.lastRefillNanos = nowNanos;
        }
    }

    private final double capacity;
    private final double refillTokensPerSecond;
    private final LongSupplier nanoClock;
    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();

    public TokenBucketRateLimiter(double capacity, double refillTokensPerSecond) {
        this(capacity, refillTokensPerSecond, System::nanoTime);
    }

    public TokenBucketRateLimiter(double capacity, double refillTokensPerSecond, LongSupplier nanoClock) {
        if (capacity < 1.0) {
            throw new IllegalArgumentException("capacity must be at least 1.0");
        }
        if (refillTokensPerSecond <= 0.0) {
            throw new IllegalArgumentException("refillTokensPerSecond must be positive");
        }
        this.capacity = capacity;
        this.refillTokensPerSecond = refillTokensPerSecond;
        this.nanoClock = Objects.requireNonNull(nanoClock, "nanoClock must not be null");
    }

    @Override
    public boolean allowRequest(String key) {
        String normalizedKey = RateLimiter.requireKey(key);
        long now = nanoClock.getAsLong();
        Bucket bucket = buckets.computeIfAbsent(normalizedKey, k -> new Bucket(capacity, now));

        synchronized (bucket) {
            long elapsedNanos = Math.max(0L, now - bucket.lastRefillNanos);
            double replenished = (elapsedNanos / NANOS_PER_SECOND) * refillTokensPerSecond;
            bucket.tokens = Math.min(capacity, bucket.tokens + replenished);
            bucket.lastRefillNanos = now;

            if (bucket.tokens >= 1.0) {
                bucket.tokens -= 1.0;
                return true;
            }
            return false;
        }
    }
}
