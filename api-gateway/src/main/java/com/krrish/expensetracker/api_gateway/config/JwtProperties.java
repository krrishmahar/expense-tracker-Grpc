package com.krrish.expensetracker.api_gateway.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JWT verification, EdDSA/JWKS caching, and key-rotation settings shared with profile-service and expense-service.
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
     * Key ID ({@code kid}) identifying the active signing key (used for HS256 or optional metadata).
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

    @Getter
    @Setter
    public static class JwksProperties {
        /**
         * HTTP(S) URI of the issuer's public JWKS endpoint (e.g. {@code http://profile-service:8081/.well-known/jwks.json}).
         */
        private String uri;

        /**
         * How long fetched JWKS keys stay cached before a scheduled refresh (Auth0 recommends 5-10 minutes).
         * Lower values stop accepting manually revoked keys faster at the cost of more JWKS fetches.
         */
        private Duration cacheTtl = Duration.ofMinutes(5);

        /**
         * Minimum interval between JWKS refetch attempts triggered by cache misses (unknown {@code kid}).
         * Prevents a batch/flood of tokens signed with unknown keys from exhausting JWKS rate limits.
         */
        private Duration minRefetchInterval = Duration.ofSeconds(30);

        /**
         * HTTP connect timeout when fetching the JWKS endpoint.
         */
        private Duration connectTimeout = Duration.ofSeconds(3);

        /**
         * HTTP request timeout when fetching the JWKS endpoint.
         */
        private Duration requestTimeout = Duration.ofSeconds(5);
    }
}
