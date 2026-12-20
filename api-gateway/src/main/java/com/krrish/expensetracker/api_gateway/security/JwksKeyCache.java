package com.krrish.expensetracker.api_gateway.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.PublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Thread-safe caching JWKS client for Ed25519 public keys with stampede protection.
 * <ul>
 *   <li>Caches fetched keys for {@code cacheTtl} (default 5 minutes; Auth0 recommends 5-10 minutes).</li>
 *   <li>Rate-limits refetches on cache miss using {@code minRefetchInterval} (default 30 seconds) so a flood
 *       of tokens with unknown {@code kid}s cannot overwhelm the JWKS endpoint or exhaust rate limits.</li>
 *   <li>Uses single-flight locking so concurrent misses trigger at most one outbound HTTP request.</li>
 *   <li>Removes revoked keys immediately upon the next successful JWKS fetch (within at most {@code cacheTtl}).</li>
 * </ul>
 */
@Slf4j
public class JwksKeyCache {

    private final URI jwksUri;
    private final Duration cacheTtl;
    private final Duration minRefetchInterval;
    private final Duration requestTimeout;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    private final ReentrantLock refreshLock = new ReentrantLock();
    private final AtomicInteger fetchCount = new AtomicInteger();

    private volatile Map<String, PublicKey> cachedKeys = Map.of();

    @Getter private volatile Instant lastSuccessfulFetch;
    @Getter private volatile Instant lastFetchAttempt;

    public JwksKeyCache(
            URI jwksUri,
            Duration cacheTtl,
            Duration minRefetchInterval,
            Duration connectTimeout,
            Duration requestTimeout,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        if (jwksUri == null) {
            throw new IllegalStateException("app.jwt.jwks.uri must not be null when using JWKS verification");
        }
        if (cacheTtl == null || cacheTtl.isNegative() || cacheTtl.isZero()) {
            throw new IllegalStateException("app.jwt.jwks.cache-ttl must be positive");
        }
        if (minRefetchInterval == null || minRefetchInterval.isNegative()) {
            throw new IllegalStateException("app.jwt.jwks.min-refetch-interval must not be negative");
        }
        this.jwksUri = jwksUri;
        this.cacheTtl = cacheTtl;
        this.minRefetchInterval = minRefetchInterval;
        this.requestTimeout = requestTimeout != null ? requestTimeout : Duration.ofSeconds(5);
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
        this.clock = clock != null ? clock : Clock.systemUTC();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout != null ? connectTimeout : Duration.ofSeconds(3))
                .build();
    }

    /**
     * Resolves an Ed25519 public key by {@code kid}, using cached keys when fresh
     * and rate-limiting outbound refetches on cache miss or expiration.
     */
    public Optional<PublicKey> getKey(String kid) {
        if (kid == null || kid.isBlank()) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        boolean fresh = isCacheFresh(now);
        Map<String, PublicKey> snapshot = cachedKeys;
        if (fresh) {
            PublicKey cached = snapshot.get(kid);
            if (cached != null) {
                return Optional.of(cached);
            }
        }

        // Cache expired or unknown kid: respect minRefetchInterval to prevent JWKS request floods.
        if (isWithinRefetchCooldown(now)) {
            return Optional.ofNullable(cachedKeys.get(kid));
        }

        refreshLock.lock();
        try {
            Instant checkNow = clock.instant();
            if (isCacheFresh(checkNow)) {
                PublicKey afterWait = cachedKeys.get(kid);
                if (afterWait != null) {
                    return Optional.of(afterWait);
                }
            }
            if (isWithinRefetchCooldown(checkNow)) {
                return Optional.ofNullable(cachedKeys.get(kid));
            }
            fetchAndSwapKeys(checkNow);
            return Optional.ofNullable(cachedKeys.get(kid));
        } finally {
            refreshLock.unlock();
        }
    }

    /**
     * Forces an immediate JWKS refresh (e.g. during controlled restart or manual revocation drill).
     */
    public void refreshNow() {
        refreshLock.lock();
        try {
            fetchAndSwapKeys(clock.instant());
        } finally {
            refreshLock.unlock();
        }
    }

    public int getFetchCount() {
        return fetchCount.get();
    }

    public Set<String> getCachedKeyIds() {
        return cachedKeys.keySet();
    }

    private boolean isCacheFresh(Instant now) {
        Instant fetched = lastSuccessfulFetch;
        return fetched != null && Duration.between(fetched, now).compareTo(cacheTtl) < 0;
    }

    private boolean isWithinRefetchCooldown(Instant now) {
        Instant attempt = lastFetchAttempt;
        return attempt != null && Duration.between(attempt, now).compareTo(minRefetchInterval) < 0;
    }

    private void fetchAndSwapKeys(Instant now) {
        fetchCount.incrementAndGet();
        try {
            HttpRequest request = HttpRequest.newBuilder(jwksUri)
                    .timeout(requestTimeout)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                log.warn("JWKS fetch from {} returned HTTP {}; keeping existing cache ({} keys)",
                        jwksUri, response.statusCode(), cachedKeys.size());
                return;
            }
            Map<String, PublicKey> parsed = parseJwks(response.body());
            cachedKeys = Collections.unmodifiableMap(parsed);
            lastSuccessfulFetch = now;
            log.info("Refreshed JWKS from {}: loaded {} Ed25519 key(s) {}", jwksUri, parsed.size(), parsed.keySet());
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("JWKS fetch from {} failed ({}); keeping existing cache ({} keys)",
                    jwksUri, ex.getClass().getSimpleName(), cachedKeys.size());
        } finally {
            // Update cooldown after the in-flight fetch finishes (under refreshLock) so concurrent
            // cold-start callers wait for the single-flight result instead of returning empty early.
            lastFetchAttempt = now;
        }
    }

    private Map<String, PublicKey> parseJwks(String json) throws Exception {
        JsonNode root = objectMapper.readTree(json);
        JsonNode keysNode = root.path("keys");
        if (!keysNode.isArray()) {
            throw new IllegalArgumentException("JWKS response missing 'keys' array");
        }
        Map<String, PublicKey> parsed = new LinkedHashMap<>();
        for (JsonNode jwk : keysNode) {
            String kty = jwk.path("kty").asText("");
            String crv = jwk.path("crv").asText("");
            String kid = jwk.path("kid").asText("");
            String use = jwk.path("use").asText("sig");
            String alg = jwk.path("alg").asText("EdDSA");
            String x = jwk.path("x").asText("");

            if (!"OKP".equals(kty) || !"Ed25519".equals(crv) || kid.isBlank() || x.isBlank()) {
                continue;
            }
            if (!"sig".equals(use) || !"EdDSA".equals(alg)) {
                continue;
            }
            try {
                parsed.put(kid, EdDsaKeyCodec.decodeRawX(x));
            } catch (RuntimeException ex) {
                log.warn("Skipping invalid Ed25519 JWK entry for kid='{}': {}", kid, ex.getMessage());
            }
        }
        return parsed;
    }
}
