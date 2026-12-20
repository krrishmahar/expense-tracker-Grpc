package com.krrish.expensetracker.api_gateway.perf;

import com.krrish.expensetracker.api_gateway.grpc.GrpcInfrastructureFailurePredicate;
import com.krrish.expensetracker.api_gateway.grpc.GrpcResilienceExecutor;
import com.krrish.expensetracker.api_gateway.grpc.GrpcRetryableFailurePredicate;
import com.krrish.expensetracker.api_gateway.ratelimit.TokenBucketRateLimiter;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import io.grpc.Status;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Deterministic performance & resilience test suite covering all 5 profiles:
 * Load, Stress, Spike, Endurance (soak), and Scalability for Rate Limiting and Resilience4j Circuit Breakers.
 */
class ResilienceAndRateLimitPerfTest {

    @Test
    void loadTestMaintainsZeroErrorsAndLowLatencyAcrossNormalTraffic() throws Exception {
        GrpcResilienceExecutor executor = newExecutor(50, 25, 20, Duration.ofSeconds(1));
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(1_000, 1_000);

        int requests = 200;
        int concurrency = 10;
        List<Long> latenciesNanos = Collections.synchronizedList(new ArrayList<>(requests));
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();

        runConcurrent(concurrency, requests, i -> {
            String key = "user-" + (i % 20);
            long start = System.nanoTime();
            if (!limiter.allowRequest(key)) {
                rejected.incrementAndGet();
                return;
            }
            executor.executeExpense(() -> "ok", true).block();
            latenciesNanos.add(System.nanoTime() - start);
            succeeded.incrementAndGet();
        });

        printReport("LOAD", requests, succeeded.get(), rejected.get(), latenciesNanos);
        assertThat(succeeded.get()).isEqualTo(requests);
        assertThat(rejected.get()).isZero();
        assertThat(percentileMs(latenciesNanos, 0.99)).isLessThan(500.0);
    }

    @Test
    void stressTestTripsCircuitBreakerUnderDownstreamFailuresAndProtectsWithBulkhead() throws Exception {
        AtomicBoolean downstreamHealthy = new AtomicBoolean(false);
        CircuitBreakerRegistry cbRegistry = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofMillis(150))
                .permittedNumberOfCallsInHalfOpenState(2)
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .recordException(new GrpcInfrastructureFailurePredicate())
                .build());
        GrpcResilienceExecutor executor = new GrpcResilienceExecutor(
                cbRegistry,
                TimeLimiterRegistry.of(TimeLimiterConfig.custom().timeoutDuration(Duration.ofMillis(500)).build()),
                RetryRegistry.of(RetryConfig.custom().maxAttempts(1).retryOnException(new GrpcRetryableFailurePredicate()).build()),
                BulkheadRegistry.of(BulkheadConfig.custom().maxConcurrentCalls(8).maxWaitDuration(Duration.ZERO).build())
        );

        int requests = 60;
        AtomicInteger downstreamErrors = new AtomicInteger();
        AtomicInteger circuitOpen = new AtomicInteger();
        AtomicInteger bulkheadRejected = new AtomicInteger();
        AtomicInteger succeeded = new AtomicInteger();
        List<Long> latenciesNanos = Collections.synchronizedList(new ArrayList<>(requests));

        runConcurrent(16, requests, i -> {
            long start = System.nanoTime();
            try {
                executor.executeExpense(() -> {
                    if (!downstreamHealthy.get()) {
                        throw Status.UNAVAILABLE.withDescription("overloaded").asRuntimeException();
                    }
                    return "ok";
                }, false).block();
                succeeded.incrementAndGet();
            } catch (CallNotPermittedException ex) {
                circuitOpen.incrementAndGet();
            } catch (BulkheadFullException ex) {
                bulkheadRejected.incrementAndGet();
            } catch (RuntimeException ex) {
                downstreamErrors.incrementAndGet();
            } finally {
                latenciesNanos.add(System.nanoTime() - start);
            }
        });

        printReport("STRESS-CB", requests, succeeded.get(), circuitOpen.get() + bulkheadRejected.get(), latenciesNanos);
        assertThat(cbRegistry.circuitBreaker("expenseService").getState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(circuitOpen.get() + bulkheadRejected.get()).isGreaterThan(0);

        // Recovery phase: downstream heals, wait for OPEN -> HALF_OPEN -> CLOSED
        downstreamHealthy.set(true);
        Thread.sleep(200);
        for (int i = 0; i < 3; i++) {
            assertThat(executor.executeExpense(() -> "recovered", false).block()).isEqualTo("recovered");
        }
        assertThat(cbRegistry.circuitBreaker("expenseService").getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void spikeTestEnforcesExactBurstCapAndRecoversAfterRefill() throws Exception {
        AtomicLong clock = new AtomicLong(1_000_000_000L);
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(10, 5, clock::get);

        int spikeSize = 200;
        AtomicInteger allowed = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        List<Long> latenciesNanos = Collections.synchronizedList(new ArrayList<>(spikeSize));

        runConcurrent(40, spikeSize, i -> {
            long start = System.nanoTime();
            if (limiter.allowRequest("ip:203.0.113.10")) {
                allowed.incrementAndGet();
            } else {
                rejected.incrementAndGet();
            }
            latenciesNanos.add(System.nanoTime() - start);
        });

        printReport("SPIKE-RL", spikeSize, allowed.get(), rejected.get(), latenciesNanos);
        assertThat(allowed.get()).isEqualTo(10);
        assertThat(rejected.get()).isEqualTo(190);

        // Advance clock by 2 seconds -> 10 tokens refilled cleanly
        clock.addAndGet(2_000_000_000L);
        int postRecoveryAllowed = 0;
        for (int i = 0; i < 15; i++) {
            if (limiter.allowRequest("ip:203.0.113.10")) {
                postRecoveryAllowed++;
            }
        }
        assertThat(postRecoveryAllowed).isEqualTo(10);
    }

    @Test
    void enduranceTestSustainsSteadyRefillCyclesWithZeroTokenDrift() {
        AtomicLong clock = new AtomicLong(0L);
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(20, 10, clock::get);

        int totalAllowed = 0;
        int totalRejected = 0;
        long start = System.nanoTime();

        // Simulate 200 consecutive 1-second windows (10 tokens/s => exactly 20 initial + 199*10 = 2010 allowed)
        for (int cycle = 0; cycle < 200; cycle++) {
            for (int req = 0; req < 15; req++) {
                if (limiter.allowRequest("soak-user")) {
                    totalAllowed++;
                } else {
                    totalRejected++;
                }
            }
            clock.addAndGet(1_000_000_000L);
        }

        double elapsedMs = (System.nanoTime() - start) / 1_000_000.0;
        System.out.printf("[PERF][ENDURANCE] cycles=200 allowed=%d rejected=%d elapsed=%.2fms%n",
                totalAllowed, totalRejected, elapsedMs);
        assertThat(totalAllowed).isEqualTo(2010);
        assertThat(totalRejected).isEqualTo(990);
    }

    @Test
    void scalabilityTestMeasuresThroughputAcrossIncreasingConcurrencyLevels() throws Exception {
        GrpcResilienceExecutor executor = newExecutor(200, 100, 64, Duration.ofSeconds(1));
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(10_000, 10_000);

        int[] levels = {1, 4, 8, 16};
        for (int threads : levels) {
            int requests = 200;
            List<Long> latenciesNanos = Collections.synchronizedList(new ArrayList<>(requests));
            AtomicInteger ok = new AtomicInteger();
            long wallStart = System.nanoTime();

            runConcurrent(threads, requests, i -> {
                long start = System.nanoTime();
                if (limiter.allowRequest("scale-" + i)) {
                    executor.executeExpense(() -> "ok", true).block();
                    ok.incrementAndGet();
                }
                latenciesNanos.add(System.nanoTime() - start);
            });

            double wallSeconds = Math.max(0.0001, (System.nanoTime() - wallStart) / 1_000_000_000.0);
            double rps = ok.get() / wallSeconds;
            System.out.printf("[PERF][SCALABILITY] threads=%d requests=%d rps=%.1f p95=%.2fms p99=%.2fms%n",
                    threads, requests, rps, percentileMs(latenciesNanos, 0.95), percentileMs(latenciesNanos, 0.99));
            assertThat(ok.get()).isEqualTo(requests);
        }
    }

    private static GrpcResilienceExecutor newExecutor(int windowSize, int minCalls, int maxConcurrent, Duration timeout) {
        return new GrpcResilienceExecutor(
                CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                        .slidingWindowSize(windowSize)
                        .minimumNumberOfCalls(minCalls)
                        .failureRateThreshold(50)
                        .recordException(new GrpcInfrastructureFailurePredicate())
                        .build()),
                TimeLimiterRegistry.of(TimeLimiterConfig.custom().timeoutDuration(timeout).build()),
                RetryRegistry.of(RetryConfig.custom().maxAttempts(2).waitDuration(Duration.ofMillis(5))
                        .retryOnException(new GrpcRetryableFailurePredicate()).build()),
                BulkheadRegistry.of(BulkheadConfig.custom().maxConcurrentCalls(maxConcurrent)
                        .maxWaitDuration(Duration.ZERO).build())
        );
    }

    private static void runConcurrent(int threads, int totalTasks, java.util.function.IntConsumer task) throws Exception {
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger index = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>(threads);
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            for (int t = 0; t < threads; t++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    int i;
                    while ((i = index.getAndIncrement()) < totalTasks) {
                        task.accept(i);
                    }
                    return null;
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> f : futures) {
                f.get(30, TimeUnit.SECONDS);
            }
        }
    }

    private static void printReport(String name, int total, int ok, int rejected, List<Long> latenciesNanos) {
        System.out.printf("[PERF][%s] total=%d ok=%d rejected=%d p50=%.2fms p95=%.2fms p99=%.2fms%n",
                name, total, ok, rejected,
                percentileMs(latenciesNanos, 0.50),
                percentileMs(latenciesNanos, 0.95),
                percentileMs(latenciesNanos, 0.99));
    }

    private static double percentileMs(List<Long> samples, double quantile) {
        if (samples.isEmpty()) {
            return 0.0;
        }
        List<Long> copy = new ArrayList<>(samples);
        Collections.sort(copy);
        int idx = Math.min(copy.size() - 1, (int) Math.ceil(quantile * copy.size()) - 1);
        return copy.get(Math.max(0, idx)) / 1_000_000.0;
    }
}
