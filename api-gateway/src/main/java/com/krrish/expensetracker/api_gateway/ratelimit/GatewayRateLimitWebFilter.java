package com.krrish.expensetracker.api_gateway.ratelimit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krrish.expensetracker.api_gateway.exception.GatewayExceptionHandler.ApiError;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RateLimiter;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;

/**
 * Bridges Spring Cloud Gateway's {@link RedisRateLimiter} and {@link KeyResolver}s onto WebFlux
 * {@code @RestController} endpoints, returning HTTP 429 with {@code X-RateLimit-*} headers when exceeded.
 *
 * <p>Registered explicitly inside {@code SecurityConfig} after authorization so authenticated
 * {@link java.security.Principal} names are available for per-user rate limiting without double-execution.
 */
@Slf4j
public class GatewayRateLimitWebFilter implements WebFilter {

    private final RedisRateLimiter redisRateLimiter;
    private final KeyResolver ipKeyResolver;
    private final KeyResolver userOrIpKeyResolver;
    private final GatewayRateLimitProperties properties;
    private final ObjectMapper objectMapper;

    public GatewayRateLimitWebFilter(
            RedisRateLimiter redisRateLimiter,
            KeyResolver ipKeyResolver,
            KeyResolver userOrIpKeyResolver,
            GatewayRateLimitProperties properties,
            ObjectMapper objectMapper
    ) {
        this.redisRateLimiter = redisRateLimiter;
        this.ipKeyResolver = Objects.requireNonNull(ipKeyResolver);
        this.userOrIpKeyResolver = Objects.requireNonNull(userOrIpKeyResolver);
        this.properties = Objects.requireNonNull(properties);
        this.objectMapper = Objects.requireNonNull(objectMapper);
    }

    @Override
    public Mono<Void> filter(
            @NonNull ServerWebExchange exchange,
            @NonNull WebFilterChain chain
    ) {
        if (!properties.isEnabled() || redisRateLimiter == null) {
            return chain.filter(exchange);
        }

        String path = exchange.getRequest().getPath().value();
        if (!path.startsWith("/api/v1/")) {
            return chain.filter(exchange);
        }

        boolean authPath = path.startsWith("/api/v1/auth/");
        String routeId = authPath ? GatewayRateLimitConfig.AUTH_ROUTE_ID : GatewayRateLimitConfig.API_ROUTE_ID;
        KeyResolver resolver = authPath ? ipKeyResolver : userOrIpKeyResolver;

        return resolver.resolve(exchange)
                .flatMap(key -> redisRateLimiter.isAllowed(routeId, key))
                .onErrorResume(ex -> {
                    if (properties.isFailOpen()) {
                        log.warn("Redis rate limiter error on path '{}'; failing open: {}", path, ex.getMessage());
                        return Mono.just(new RateLimiter.Response(true, java.util.Map.of()));
                    }
                    return Mono.error(ex);
                })
                .defaultIfEmpty(new RateLimiter.Response(true, java.util.Map.of()))
                .flatMap(response -> {
                    response.getHeaders().forEach((header, value) ->
                            exchange.getResponse().getHeaders().putIfAbsent(header, java.util.List.of(value)));
                    if (response.isAllowed()) {
                        return chain.filter(exchange);
                    }
                    return writeTooManyRequests(exchange);
                });
    }

    private Mono<Void> writeTooManyRequests(ServerWebExchange exchange) {
        var response = exchange.getResponse();
        response.setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
        response.getHeaders().set(HttpHeaders.RETRY_AFTER, "1");
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);

        ApiError body = new ApiError(
                Instant.now(),
                HttpStatus.TOO_MANY_REQUESTS.value(),
                HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(),
                "Rate limit exceeded. Please retry later."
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
}
