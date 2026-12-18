package com.krrish.expensetracker.api_gateway.ratelimit;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Thread-safe Fixed Window Counter rate limiter backed by monotonic {@link System#nanoTime()} ticks.
 *
 * <p>Uses {@link ConcurrentHashMap#compute} so window rollover and counter increments execute
 * atomically per key without TOCTOU races.
 */
public final class FixedWindowRateLimiter implements RateLimiter {

    private record WindowState(long windowId, int count) {
    }

    private final int maxRequests;
    private final long windowDurationNanos;
    private final LongSupplier nanoClock;
    private final ConcurrentHashMap<String, WindowState> windows = new ConcurrentHashMap<>();

    public FixedWindowRateLimiter(int maxRequests, Duration window) {
        this(maxRequests, window, System::nanoTime);
    }

    public FixedWindowRateLimiter(int maxRequests, Duration window, LongSupplier nanoClock) {
        if (maxRequests <= 0) {
            throw new IllegalArgumentException("maxRequests must be positive");
        }
        Objects.requireNonNull(window, "window must not be null");
        long durationNanos = window.toNanos();
        if (durationNanos <= 0) {
            throw new IllegalArgumentException("window duration must be positive");
        }
        this.maxRequests = maxRequests;
        this.windowDurationNanos = durationNanos;
        this.nanoClock = Objects.requireNonNull(nanoClock, "nanoClock must not be null");
    }

    @Override
    public boolean allowRequest(String key) {
        String normalizedKey = RateLimiter.requireKey(key);
        // floorDiv prevents a double-width zero window if System.nanoTime() crosses 0.
        long currentWindow = Math.floorDiv(nanoClock.getAsLong(), windowDurationNanos);
        boolean[] allowed = {false};

        windows.compute(normalizedKey, (k, existing) -> {
            if (existing == null || existing.windowId() != currentWindow) {
                allowed[0] = true;
                return new WindowState(currentWindow, 1);
            }
            if (existing.count() < maxRequests) {
                allowed[0] = true;
                return new WindowState(currentWindow, existing.count() + 1);
            }
            return existing;
        });

        return allowed[0];
    }
}
