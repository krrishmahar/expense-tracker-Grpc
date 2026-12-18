package com.krrish.expensetracker.api_gateway.ratelimit;

/**
 * Minimal contract for Stage 1 in-memory rate-limiter prototypes.
 */
public interface RateLimiter {

    /**
     * Attempts to consume one permit for the given caller key (for example IP address or user email).
     *
     * @param key non-blank caller identifier
     * @return {@code true} if the request is permitted, {@code false} if rate-limited
     */
    boolean allowRequest(String key);

    /**
     * Validates that a caller key is present and non-blank before bucket lookup.
     */
    static String requireKey(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Rate limit key must not be blank");
        }
        return key;
    }
}
