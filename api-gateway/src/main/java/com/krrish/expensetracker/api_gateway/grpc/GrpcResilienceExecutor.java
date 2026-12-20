package com.krrish.expensetracker.api_gateway.grpc;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.reactor.bulkhead.operator.BulkheadOperator;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import io.github.resilience4j.reactor.retry.RetryOperator;
import io.github.resilience4j.reactor.timelimiter.TimeLimiterOperator;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import io.grpc.StatusRuntimeException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Executes blocking gRPC calls on {@link Schedulers#boundedElastic()} protected by per-service
 * Resilience4j Bulkhead, TimeLimiter, CircuitBreaker, and (for idempotent reads) Retry operators,
 * recording low-cardinality {@code grpc.client.requests} latency metrics.
 */
@Component
public class GrpcResilienceExecutor {

    public static final String PROFILE_SERVICE = "profileService";
    public static final String EXPENSE_SERVICE = "expenseService";
    private static final String METRIC_GRPC_CLIENT = "grpc.client.requests";

    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final TimeLimiterRegistry timeLimiterRegistry;
    private final RetryRegistry retryRegistry;
    private final BulkheadRegistry bulkheadRegistry;
    private final MeterRegistry meterRegistry;

    public GrpcResilienceExecutor(
            CircuitBreakerRegistry circuitBreakerRegistry,
            TimeLimiterRegistry timeLimiterRegistry,
            RetryRegistry retryRegistry,
            BulkheadRegistry bulkheadRegistry
    ) {
        this(circuitBreakerRegistry, timeLimiterRegistry, retryRegistry, bulkheadRegistry, null);
    }

    @Autowired
    public GrpcResilienceExecutor(
            CircuitBreakerRegistry circuitBreakerRegistry,
            TimeLimiterRegistry timeLimiterRegistry,
            RetryRegistry retryRegistry,
            BulkheadRegistry bulkheadRegistry,
            MeterRegistry meterRegistry
    ) {
        this.circuitBreakerRegistry = Objects.requireNonNull(circuitBreakerRegistry);
        this.timeLimiterRegistry = Objects.requireNonNull(timeLimiterRegistry);
        this.retryRegistry = Objects.requireNonNull(retryRegistry);
        this.bulkheadRegistry = Objects.requireNonNull(bulkheadRegistry);
        this.meterRegistry = meterRegistry;
    }

    public <T> Mono<T> executeProfile(Callable<T> callable, boolean idempotent) {
        return execute(PROFILE_SERVICE, callable, idempotent);
    }

    public <T> Mono<T> executeExpense(Callable<T> callable, boolean idempotent) {
        return execute(EXPENSE_SERVICE, callable, idempotent);
    }

    public <T> Mono<T> execute(String serviceName, Callable<T> callable, boolean idempotent) {
        Bulkhead bulkhead = bulkheadRegistry.bulkhead(serviceName);
        TimeLimiter timeLimiter = timeLimiterRegistry.timeLimiter(serviceName);
        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker(serviceName);

        AtomicLong startNanos = new AtomicLong();
        AtomicReference<String> outcome = new AtomicReference<>("CANCELLED");

        Mono<T> pipeline = Mono.fromCallable(callable)
                .subscribeOn(Schedulers.boundedElastic())
                .transformDeferred(BulkheadOperator.of(bulkhead))
                .transformDeferred(TimeLimiterOperator.of(timeLimiter))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker));

        if (idempotent) {
            Retry retry = retryRegistry.retry(serviceName);
            pipeline = pipeline.transformDeferred(RetryOperator.of(retry));
        }

        if (meterRegistry == null) {
            return pipeline;
        }

        return pipeline
                .doOnSubscribe(s -> startNanos.set(System.nanoTime()))
                .doOnSuccess(ignored -> outcome.set("OK"))
                .doOnError(ex -> outcome.set(classifyOutcome(ex)))
                .doFinally(signal -> {
                    long started = startNanos.get();
                    if (started > 0L) {
                        Timer.builder(METRIC_GRPC_CLIENT)
                                .description("Gateway gRPC client call duration and status")
                                .tag("service", serviceName)
                                .tag("outcome", outcome.get())
                                .register(meterRegistry)
                                .record(System.nanoTime() - started, TimeUnit.NANOSECONDS);
                    }
                });
    }

    private static String classifyOutcome(Throwable ex) {
        if (ex instanceof StatusRuntimeException sre) {
            return sre.getStatus().getCode().name();
        }
        return ex.getClass().getSimpleName();
    }
}
