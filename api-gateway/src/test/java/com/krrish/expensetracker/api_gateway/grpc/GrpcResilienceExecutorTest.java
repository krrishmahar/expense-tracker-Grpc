package com.krrish.expensetracker.api_gateway.grpc;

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
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class GrpcResilienceExecutorTest {

    @Test
    void circuitBreakerIgnoresClient4xxAndTransitionsOpenHalfOpenClosedOnInfraFailures() {
        CircuitBreakerConfig cbConfig = CircuitBreakerConfig.custom()
                .slidingWindowSize(4)
                .minimumNumberOfCalls(4)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofMillis(100))
                .permittedNumberOfCallsInHalfOpenState(2)
                .automaticTransitionFromOpenToHalfOpenEnabled(false)
                .recordException(new GrpcInfrastructureFailurePredicate())
                .build();

        // Client 4xx (NOT_FOUND) must NOT trip the circuit breaker
        CircuitBreakerRegistry cbRegistry = CircuitBreakerRegistry.of(cbConfig);
        GrpcResilienceExecutor isolatedExecutor = new GrpcResilienceExecutor(
                cbRegistry,
                TimeLimiterRegistry.of(TimeLimiterConfig.custom().timeoutDuration(Duration.ofSeconds(2)).build()),
                RetryRegistry.of(RetryConfig.custom().maxAttempts(1).build()),
                BulkheadRegistry.ofDefaults()
        );

        for (int i = 0; i < 6; i++) {
            StepVerifier.create(isolatedExecutor.executeExpense(() -> {
                        throw Status.NOT_FOUND.withDescription("missing").asRuntimeException();
                    }, false))
                    .expectError()
                    .verify();
        }
        CircuitBreaker expenseCb = cbRegistry.circuitBreaker(GrpcResilienceExecutor.EXPENSE_SERVICE);
        assertThat(expenseCb.getState()).isEqualTo(CircuitBreaker.State.CLOSED);

        // Infrastructure failures (UNAVAILABLE) trip CLOSED -> OPEN
        for (int i = 0; i < 4; i++) {
            StepVerifier.create(isolatedExecutor.executeExpense(() -> {
                        throw Status.UNAVAILABLE.withDescription("down").asRuntimeException();
                    }, false))
                    .expectError()
                    .verify();
        }
        assertThat(expenseCb.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        // OPEN fast-fails with CallNotPermittedException
        StepVerifier.create(isolatedExecutor.executeExpense(() -> "never-called", false))
                .expectError(CallNotPermittedException.class)
                .verify();

        // Transition OPEN -> HALF_OPEN -> CLOSED after 2 successful probes
        expenseCb.transitionToHalfOpenState();
        assertThat(expenseCb.getState()).isEqualTo(CircuitBreaker.State.HALF_OPEN);

        StepVerifier.create(isolatedExecutor.executeExpense(() -> "ok-1", false))
                .expectNext("ok-1")
                .verifyComplete();
        StepVerifier.create(isolatedExecutor.executeExpense(() -> "ok-2", false))
                .expectNext("ok-2")
                .verifyComplete();
        assertThat(expenseCb.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void timeLimiterCancelsSlowGrpcCalls() {
        TimeLimiterConfig tlConfig = TimeLimiterConfig.custom()
                .timeoutDuration(Duration.ofMillis(100))
                .cancelRunningFuture(true)
                .build();
        GrpcResilienceExecutor executor = new GrpcResilienceExecutor(
                CircuitBreakerRegistry.ofDefaults(),
                TimeLimiterRegistry.of(tlConfig),
                RetryRegistry.of(RetryConfig.custom().maxAttempts(1).build()),
                BulkheadRegistry.ofDefaults()
        );

        StepVerifier.create(executor.executeExpense(() -> {
                    Thread.sleep(500);
                    return "late";
                }, false))
                .expectError(TimeoutException.class)
                .verify();
    }

    @Test
    void retryAppliesOnlyToIdempotentReadsOnTransientFailures() {
        RetryConfig retryConfig = RetryConfig.custom()
                .maxAttempts(3)
                .waitDuration(Duration.ofMillis(10))
                .retryOnException(new GrpcRetryableFailurePredicate())
                .build();

        GrpcResilienceExecutor executor = new GrpcResilienceExecutor(
                CircuitBreakerRegistry.ofDefaults(),
                TimeLimiterRegistry.ofDefaults(),
                RetryRegistry.of(retryConfig),
                BulkheadRegistry.ofDefaults()
        );

        AtomicInteger readAttempts = new AtomicInteger();
        StepVerifier.create(executor.executeExpense(() -> {
                    if (readAttempts.incrementAndGet() < 3) {
                        throw Status.UNAVAILABLE.withDescription("blip").asRuntimeException();
                    }
                    return "recovered";
                }, true))
                .expectNext("recovered")
                .verifyComplete();
        assertThat(readAttempts.get()).isEqualTo(3);

        // Non-idempotent write must NEVER retry
        AtomicInteger writeAttempts = new AtomicInteger();
        StepVerifier.create(executor.executeExpense(() -> {
                    writeAttempts.incrementAndGet();
                    throw Status.UNAVAILABLE.withDescription("down").asRuntimeException();
                }, false))
                .expectError()
                .verify();
        assertThat(writeAttempts.get()).isEqualTo(1);
    }

    @Test
    void bulkheadIsolatesExpenseConcurrencyAndPreservesProfileService() throws Exception {
        BulkheadConfig bhConfig = BulkheadConfig.custom()
                .maxConcurrentCalls(2)
                .maxWaitDuration(Duration.ZERO)
                .build();
        GrpcResilienceExecutor executor = new GrpcResilienceExecutor(
                CircuitBreakerRegistry.ofDefaults(),
                TimeLimiterRegistry.of(TimeLimiterConfig.custom().timeoutDuration(Duration.ofSeconds(5)).build()),
                RetryRegistry.of(RetryConfig.custom().maxAttempts(1).build()),
                BulkheadRegistry.of(bhConfig)
        );

        CountDownLatch inFlight = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);

        Mono<String> slow1 = executor.executeExpense(() -> {
            inFlight.countDown();
            release.await(3, TimeUnit.SECONDS);
            return "1";
        }, false);
        Mono<String> slow2 = executor.executeExpense(() -> {
            inFlight.countDown();
            release.await(3, TimeUnit.SECONDS);
            return "2";
        }, false);

        var sub1 = slow1.subscribe();
        var sub2 = slow2.subscribe();
        try {
            assertThat(inFlight.await(2, TimeUnit.SECONDS)).isTrue();

            // 3rd concurrent expense call exceeds bulkhead(2)
            StepVerifier.create(executor.executeExpense(() -> "3", false))
                    .expectError(BulkheadFullException.class)
                    .verify();

            // Separate profileService bulkhead remains completely available
            StepVerifier.create(executor.executeProfile(() -> "login-ok", true))
                    .expectNext("login-ok")
                    .verifyComplete();
        } finally {
            release.countDown();
            sub1.dispose();
            sub2.dispose();
        }
    }
}
