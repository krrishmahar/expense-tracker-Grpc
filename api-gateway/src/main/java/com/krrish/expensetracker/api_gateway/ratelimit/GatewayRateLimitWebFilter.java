package com.krrish.expensetracker.api_gateway.ratelimit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krrish.expensetracker.api_gateway.exception.GatewayExceptionHandler.ApiError;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RateLimiter;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Enforces endpoint-sensitivity distributed Redis Token Bucket rate limiting across WebFlux
 * {@code @RestController} endpoints, returning exact {@code Retry-After} and {@code X-RateLimit-*} headers
 * and recording low-cardinality Micrometer metrics ({@code gateway.ratelimit.*}).
 *
 * <p>Internal gRPC service-to-service traffic never traverses this HTTP filter and is unaffected.
 */
@Slf4j
public class GatewayRateLimitWebFilter implements WebFilter {

    public static final String POLICY_HEADER = "X-RateLimit-Policy";

    private static final String METRIC_DECISIONS = "gateway.ratelimit.decisions";
    private static final String METRIC_REDIS_LATENCY = "gateway.ratelimit.redis.latency";

    private final RedisTokenBucketRateLimiter tokenBucketRateLimiter;
    private final RedisRateLimiter redisRateLimiter;
    private final KeyResolver ipKeyResolver;
    private final KeyResolver userOrIpKeyResolver;
    private final GatewayRateLimitProperties properties;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;

    /**
     * Backwards-compatible constructor used by existing integration tests wrapping {@link RedisRateLimiter}.
     */
    public GatewayRateLimitWebFilter(
            RedisRateLimiter redisRateLimiter,
            KeyResolver ipKeyResolver,
            KeyResolver userOrIpKeyResolver,
            GatewayRateLimitProperties properties,
            ObjectMapper objectMapper
    ) {
        this(null, redisRateLimiter, ipKeyResolver, userOrIpKeyResolver, properties, objectMapper, null);
    }

    /**
     * Production constructor using atomic {@link RedisTokenBucketRateLimiter} with exact {@code Retry-After}
     * calculation and Micrometer telemetry.
     */
    public GatewayRateLimitWebFilter(
            RedisTokenBucketRateLimiter tokenBucketRateLimiter,
            KeyResolver ipKeyResolver,
            KeyResolver userOrIpKeyResolver,
            GatewayRateLimitProperties properties,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry
    ) {
        this(tokenBucketRateLimiter, null, ipKeyResolver, userOrIpKeyResolver, properties, objectMapper, meterRegistry);
    }

    private GatewayRateLimitWebFilter(
            RedisTokenBucketRateLimiter tokenBucketRateLimiter,
            RedisRateLimiter redisRateLimiter,
            KeyResolver ipKeyResolver,
            KeyResolver userOrIpKeyResolver,
            GatewayRateLimitProperties properties,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry
    ) {
        this.tokenBucketRateLimiter = tokenBucketRateLimiter;
        this.redisRateLimiter = redisRateLimiter;
        this.ipKeyResolver = Objects.requireNonNull(ipKeyResolver);
        this.userOrIpKeyResolver = Objects.requireNonNull(userOrIpKeyResolver);
        this.properties = Objects.requireNonNull(properties);
        this.objectMapper = Objects.requireNonNull(objectMapper);
        this.meterRegistry = meterRegistry;
    }

    @Override
    public Mono<Void> filter(
            @NonNull ServerWebExchange exchange,
            @NonNull WebFilterChain chain
    ) {
        if (!properties.isEnabled() || (tokenBucketRateLimiter == null && redisRateLimiter == null)) {
            return chain.filter(exchange);
        }

        String path = exchange.getRequest().getPath().value();
        if (!path.startsWith("/api/v1/")) {
            return chain.filter(exchange);
        }

        PolicySelection selection = classify(path, exchange.getRequest().getMethod());
        KeyResolver resolver = selection.ipScoped() ? ipKeyResolver : userOrIpKeyResolver;

        if (tokenBucketRateLimiter != null) {
            return enforceWithTokenBucket(exchange, chain, selection, resolver);
        }
        return enforceWithLegacyRedisRateLimiter(exchange, chain, selection, resolver);
    }

    private Mono<Void> enforceWithTokenBucket(
            ServerWebExchange exchange,
            WebFilterChain chain,
            PolicySelection selection,
            KeyResolver resolver
    ) {
        return resolver.resolve(exchange)
                .flatMap(identity -> {
                    String redisKey = "rl:" + selection.name() + ":" + identity;
                    long startNanos = System.nanoTime();
                    return tokenBucketRateLimiter.allowRequest(
                                    redisKey,
                                    selection.policy().getBurstCapacity(),
                                    selection.policy().getReplenishRate()
                            )
                            .doFinally(signal -> recordLatency(selection.name(), System.nanoTime() - startNanos));
                })
                .flatMap(decision -> {
                    HttpHeaders headers = exchange.getResponse().getHeaders();
                    headers.set(POLICY_HEADER, selection.name());
                    headers.set(RedisRateLimiter.REMAINING_HEADER, String.valueOf(decision.remainingTokens()));
                    headers.set(RedisRateLimiter.BURST_CAPACITY_HEADER, String.valueOf(selection.policy().getBurstCapacity()));
                    headers.set(RedisRateLimiter.REPLENISH_RATE_HEADER, String.valueOf(selection.policy().getReplenishRate()));
                    if (decision.allowed()) {
                        recordDecision(selection.name(), "allowed");
                        return chain.filter(exchange);
                    }
                    recordDecision(selection.name(), "rejected");
                    long retryAfterSeconds = Math.max(1L, (long) Math.ceil(decision.retryAfterMs() / 1000.0));
                    return writeTooManyRequests(exchange, retryAfterSeconds, selection.name());
                })
                .onErrorResume(ex -> {
                    if (properties.isFailOpen()) {
                        recordDecision(selection.name(), "fail_open");
                        log.warn("Redis rate limiter error for policy '{}'; failing open: {}",
                                selection.name(), ex.getMessage());
                        return chain.filter(exchange);
                    }
                    return Mono.error(ex);
                });
    }

    private Mono<Void> enforceWithLegacyRedisRateLimiter(
            ServerWebExchange exchange,
            WebFilterChain chain,
            PolicySelection selection,
            KeyResolver resolver
    ) {
        String routeId = "auth".equals(selection.name())
                ? GatewayRateLimitConfig.AUTH_ROUTE_ID
                : GatewayRateLimitConfig.API_ROUTE_ID;

        return resolver.resolve(exchange)
                .flatMap(key -> redisRateLimiter.isAllowed(routeId, key))
                .onErrorResume(ex -> {
                    if (properties.isFailOpen()) {
                        recordDecision(selection.name(), "fail_open");
                        log.warn("Redis rate limiter error for policy '{}'; failing open: {}",
                                selection.name(), ex.getMessage());
                        return Mono.just(new RateLimiter.Response(true, Map.of()));
                    }
                    return Mono.error(ex);
                })
                .defaultIfEmpty(new RateLimiter.Response(true, Map.of()))
                .flatMap(response -> {
                    response.getHeaders().forEach((header, value) ->
                            exchange.getResponse().getHeaders().putIfAbsent(header, List.of(value)));
                    exchange.getResponse().getHeaders().putIfAbsent(POLICY_HEADER, List.of(selection.name()));
                    if (response.isAllowed()) {
                        recordDecision(selection.name(), "allowed");
                        return chain.filter(exchange);
                    }
                    recordDecision(selection.name(), "rejected");
                    return writeTooManyRequests(exchange, 1L, selection.name());
                });
    }

    PolicySelection classify(String path, HttpMethod method) {
        if (path.startsWith("/api/v1/auth/")) {
            return new PolicySelection("auth", properties.getAuth(), true);
        }
        if (path.equals("/api/v1/balance") || path.startsWith("/api/v1/balance/")) {
            return new PolicySelection("report", properties.getReport(), false);
        }
        if (method == HttpMethod.GET || method == HttpMethod.HEAD || method == HttpMethod.OPTIONS) {
            return new PolicySelection("read", properties.getRead(), false);
        }
        return new PolicySelection("write", properties.getWrite(), false);
    }

    private void recordDecision(String policy, String outcome) {
        if (meterRegistry != null) {
            meterRegistry.counter(METRIC_DECISIONS, "policy", policy, "outcome", outcome).increment();
        }
    }

    private void recordLatency(String policy, long elapsedNanos) {
        if (meterRegistry != null) {
            Timer.builder(METRIC_REDIS_LATENCY)
                    .description("Latency of Redis token-bucket rate-limit evaluation")
                    .tag("policy", policy)
                    .register(meterRegistry)
                    .record(elapsedNanos, TimeUnit.NANOSECONDS);
        }
    }

    private Mono<Void> writeTooManyRequests(ServerWebExchange exchange, long retryAfterSeconds, String policy) {
        var response = exchange.getResponse();
        response.setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
        response.getHeaders().set(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);

        ApiError body = new ApiError(
                Instant.now(),
                HttpStatus.TOO_MANY_REQUESTS.value(),
                HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(),
                "Rate limit exceeded for policy '" + policy + "'. Retry after " + retryAfterSeconds + "s."
        );

        byte[] bytes;
        try {
            bytes = objectMapper.writeValueAsBytes(body);
        } catch (JsonProcessingException ex) {
            bytes = "{\"status\":429,\"error\":\"Too Many Requests\",\"message\":\"Rate limit exceeded.\"}"
                    .getBytes(StandardCharsets.UTF_8);
        }

        DataBuffer buffer = response.bufferFactory().wrap(bytes);
        return response.writeWith(Mono.just(buffer));
    }

    record PolicySelection(String name, GatewayRateLimitProperties.RoutePolicy policy, boolean ipScoped) {
    }
}
