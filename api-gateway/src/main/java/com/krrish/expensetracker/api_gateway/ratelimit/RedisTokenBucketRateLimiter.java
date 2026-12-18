package com.krrish.expensetracker.api_gateway.ratelimit;

import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;

/**
 * Stage 2 distributed Token Bucket rate limiter backed by an atomic Redis Lua script.
 *
 * <p>Uses a single Redis Hash per caller key ({@code rl:auth:ip:<ip>} or {@code rl:api:user:<email>})
 * with Redis server {@code TIME} and {@code PEXPIRE} auto-eviction.
 */
@Component
public class RedisTokenBucketRateLimiter {

    public record Decision(boolean allowed, long remainingTokens, long retryAfterMs) {
    }

    private final ReactiveStringRedisTemplate redisTemplate;
    private final DefaultRedisScript<List> tokenBucketScript;

    public RedisTokenBucketRateLimiter(ReactiveStringRedisTemplate redisTemplate) {
        this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
        this.tokenBucketScript = new DefaultRedisScript<>();
        this.tokenBucketScript.setLocation(new ClassPathResource("scripts/token_bucket.lua"));
        this.tokenBucketScript.setResultType(List.class);
    }

    public static String authIpKey(String clientIp) {
        return "rl:auth:ip:" + RateLimiter.requireKey(clientIp);
    }

    public static String apiUserKey(String userPrincipal) {
        return "rl:api:user:" + RateLimiter.requireKey(userPrincipal);
    }

    public Mono<Decision> allowRequest(String key, double capacity, double refillTokensPerSecond) {
        return allowRequest(key, capacity, refillTokensPerSecond, 1);
    }

    public Mono<Decision> allowRequest(
            String key,
            double capacity,
            double refillTokensPerSecond,
            int requestedTokens
    ) {
        String normalizedKey = RateLimiter.requireKey(key);
        if (capacity < 1.0 || refillTokensPerSecond <= 0.0 || requestedTokens <= 0) {
            throw new IllegalArgumentException("Invalid token bucket parameters");
        }

        List<String> args = List.of(
                String.valueOf(capacity),
                String.valueOf(refillTokensPerSecond),
                String.valueOf(requestedTokens)
        );

        return redisTemplate.execute(tokenBucketScript, List.of(normalizedKey), args)
                .next()
                .map(raw -> {
                    long allowedFlag = toLong(raw.get(0));
                    long remaining = toLong(raw.get(1));
                    long retryAfterMs = toLong(raw.get(2));
                    return new Decision(allowedFlag == 1L, remaining, retryAfterMs);
                });
    }

    private static long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        return Long.parseLong(String.valueOf(value));
    }
}
