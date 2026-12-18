package com.krrish.expensetracker.api_gateway.ratelimit;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RateLimiterTest {

    @Test
    void fixedWindowAllowsUpToLimitResetsOnNextWindowAndShowsBoundaryBurst() {
        AtomicLong clockNanos = new AtomicLong(Duration.ofSeconds(9).toNanos());
        FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(3, Duration.ofSeconds(10), clockNanos::get);

        // Window 0 [0s, 10s): 3 allowed, 4th rejected
        assertThat(limiter.allowRequest("ip:10.0.0.1")).isTrue();
        assertThat(limiter.allowRequest("ip:10.0.0.1")).isTrue();
        assertThat(limiter.allowRequest("ip:10.0.0.1")).isTrue();
        assertThat(limiter.allowRequest("ip:10.0.0.1")).isFalse();

        // Crossing into Window 1 [10s, 20s) 1ms later allows another full burst (boundary burst = 6 in ~1s)
        clockNanos.set(Duration.ofSeconds(10).toNanos() + Duration.ofMillis(1).toNanos());
        assertThat(limiter.allowRequest("ip:10.0.0.1")).isTrue();
        assertThat(limiter.allowRequest("ip:10.0.0.1")).isTrue();
        assertThat(limiter.allowRequest("ip:10.0.0.1")).isTrue();
        assertThat(limiter.allowRequest("ip:10.0.0.1")).isFalse();
    }

    @Test
    void fixedWindowHandlesNegativeNanoTimeOriginWithoutDoubleWidthZeroWindow() {
        AtomicLong clockNanos = new AtomicLong(-Duration.ofSeconds(1).toNanos());
        FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(2, Duration.ofSeconds(10), clockNanos::get);

        // Window -1 [-10s, 0s)
        assertThat(limiter.allowRequest("user:a")).isTrue();
        assertThat(limiter.allowRequest("user:a")).isTrue();
        assertThat(limiter.allowRequest("user:a")).isFalse();

        // Crossing 0 into Window 0 [0s, 10s) must roll over cleanly
        clockNanos.set(Duration.ofSeconds(1).toNanos());
        assertThat(limiter.allowRequest("user:a")).isTrue();
    }

    @Test
    void tokenBucketSupportsBurstFractionalRefillAndCapacityClamp() {
        AtomicLong clockNanos = new AtomicLong(1_000_000_000L);
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(3.0, 2.0, clockNanos::get);

        // Initial burst of 3 permits
        assertThat(limiter.allowRequest("user:alice@example.com")).isTrue();
        assertThat(limiter.allowRequest("user:alice@example.com")).isTrue();
        assertThat(limiter.allowRequest("user:alice@example.com")).isTrue();
        assertThat(limiter.allowRequest("user:alice@example.com")).isFalse();

        // +250ms at 2 tokens/sec = 0.5 tokens (still < 1.0, must reject without losing the 0.5 remainder)
        clockNanos.addAndGet(Duration.ofMillis(250).toNanos());
        assertThat(limiter.allowRequest("user:alice@example.com")).isFalse();

        // Another +250ms = 0.5 + 0.5 = 1.0 token -> allows 1 request
        clockNanos.addAndGet(Duration.ofMillis(250).toNanos());
        assertThat(limiter.allowRequest("user:alice@example.com")).isTrue();
        assertThat(limiter.allowRequest("user:alice@example.com")).isFalse();

        // Long idle (+60s) must clamp tokens at capacity (3.0), not accumulate 120 tokens
        clockNanos.addAndGet(Duration.ofSeconds(60).toNanos());
        assertThat(limiter.allowRequest("user:alice@example.com")).isTrue();
        assertThat(limiter.allowRequest("user:alice@example.com")).isTrue();
        assertThat(limiter.allowRequest("user:alice@example.com")).isTrue();
        assertThat(limiter.allowRequest("user:alice@example.com")).isFalse();
    }

    @Test
    void tokenBucketIsolatesKeysAndGuardsBackwardClock() {
        AtomicLong clockNanos = new AtomicLong(5_000_000_000L);
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(1.0, 1.0, clockNanos::get);

        assertThat(limiter.allowRequest("ip:1.1.1.1")).isTrue();
        assertThat(limiter.allowRequest("ip:1.1.1.1")).isFalse();
        assertThat(limiter.allowRequest("ip:2.2.2.2")).isTrue();

        // Clock moves backward: should neither throw nor mint free tokens
        clockNanos.set(1_000_000_000L);
        assertThat(limiter.allowRequest("ip:1.1.1.1")).isFalse();
    }

    @Test
    void fixedWindowEnforcesExactLimitUnderConcurrentBurst() throws Exception {
        AtomicLong frozenClock = new AtomicLong(123_456_789L);
        FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(15, Duration.ofSeconds(30), frozenClock::get);

        int allowed = runConcurrentBurst(limiter, "ip:burst", 64);
        assertThat(allowed).isEqualTo(15);
    }

    @Test
    void tokenBucketEnforcesExactCapacityUnderConcurrentBurst() throws Exception {
        AtomicLong frozenClock = new AtomicLong(987_654_321L);
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(15.0, 5.0, frozenClock::get);

        int allowed = runConcurrentBurst(limiter, "user:burst", 124);
        assertThat(allowed).isEqualTo(15);
    }

    @Test
    void validatesConfigurationAndKeys() {
        assertThatThrownBy(() -> new FixedWindowRateLimiter(0, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FixedWindowRateLimiter(1, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TokenBucketRateLimiter(0.5, 1.0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TokenBucketRateLimiter(1.0, 0.0))
                .isInstanceOf(IllegalArgumentException.class);

        RateLimiter limiter = new TokenBucketRateLimiter(1.0, 1.0);
        assertThatThrownBy(() -> limiter.allowRequest("   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> limiter.allowRequest(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static int runConcurrentBurst(RateLimiter limiter, String key, int threads) throws Exception {
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger allowedCount = new AtomicInteger();

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new ArrayList<>(threads);
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    if (limiter.allowRequest(key)) {
                        allowedCount.incrementAndGet();
                    }
                    return null;
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> future : futures) {
                future.get(5, TimeUnit.SECONDS);
            }
        }
        return allowedCount.get();
    }
}
