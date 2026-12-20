package com.krrish.expensetracker.expense_service.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Configuration properties for JWT token validation, EdDSA/JWKS caching, and key rotation.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.jwt")
public class JwtProperties {
    /**
     * Verification algorithm: {@code EdDSA} (recommended asymmetric Ed25519 + JWKS) or {@code HS256} (legacy symmetric).
     */
    private String algorithm = "HS256";

    /**
     * Key ID ({@code kid}) identifying the active signing key.
     */
    private String activeKeyId = "v1";

    /**
     * Active HMAC secret (>= 32 UTF-8 bytes) mapped to {@link #activeKeyId} when using HS256.
     */
    private String secret;

    /**
     * Structured map of {@code kid -> secret} used for HS256 verification during rotation windows.
     */
    private Map<String, String> keys = new LinkedHashMap<>();

    /**
     * Comma-separated {@code kid:secret} pairs for previous HS256 verification keys during rotation.
     */
    private String previousKeys;

    /**
     * JWKS endpoint, cache TTL (5-10 min recommended), and cache-miss refetch rate-limit settings.
     */
    private JwksProperties jwks = new JwksProperties();

    /**
     * Optional static Ed25519 public keys (useful for offline/air-gapped deployments or unit tests).
     */
    private Map<String, String> eddsaPublicKeys = new LinkedHashMap<>();

    private long expirationMs = 86_400_000L;

    @Getter
    @Setter
    public static class JwksProperties {
        private String uri;
        private Duration cacheTtl = Duration.ofMinutes(5);
        private Duration minRefetchInterval = Duration.ofSeconds(30);
        private Duration connectTimeout = Duration.ofSeconds(3);
        private Duration requestTimeout = Duration.ofSeconds(5);
    }
}
