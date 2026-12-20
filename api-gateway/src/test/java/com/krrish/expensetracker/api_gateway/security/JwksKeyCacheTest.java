package com.krrish.expensetracker.api_gateway.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krrish.expensetracker.api_gateway.config.JwtProperties;
import com.sun.net.httpserver.HttpServer;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.EdECPrivateKey;
import java.security.interfaces.EdECPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class JwksKeyCacheTest {

    private HttpServer jwksServer;
    private URI jwksUri;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AtomicReference<String> jwksBody = new AtomicReference<>();
    private final AtomicInteger jwksStatus = new AtomicInteger(200);
    private final AtomicInteger serverHits = new AtomicInteger();

    private KeyPair kpV1;
    private KeyPair kpV2;

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("Ed25519");
        kpV1 = gen.generateKeyPair();
        kpV2 = gen.generateKeyPair();
        jwksBody.set(buildJwksJson(Map.of("ed25519-v1", (EdECPublicKey) kpV1.getPublic())));
        jwksStatus.set(200);
        serverHits.set(0);

        jwksServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        jwksServer.createContext("/.well-known/jwks.json", exchange -> {
            serverHits.incrementAndGet();
            byte[] payload = jwksBody.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(jwksStatus.get(), payload.length);
            exchange.getResponseBody().write(payload);
            exchange.close();
        });
        jwksServer.start();
        jwksUri = URI.create("http://127.0.0.1:" + jwksServer.getAddress().getPort() + "/.well-known/jwks.json");
    }

    @AfterEach
    void tearDown() {
        if (jwksServer != null) {
            jwksServer.stop(0);
        }
    }

    @Test
    void cachesKeysForTtlAndStopsAcceptingRevokedKeysAfterExpiry() throws IOException {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-20T00:00:00Z"));
        JwtService jwtService = newEdDsaJwtService(clock, Duration.ofMinutes(5), Duration.ofSeconds(30));

        String tokenV1 = signEdDsa(kpV1, "ed25519-v1", "alice@example.com", 3600);
        String tokenV2 = signEdDsa(kpV2, "ed25519-v2", "bob@example.com", 3600);

        // First call populates cache; subsequent 50 calls within 5m hit cache only.
        for (int i = 0; i < 50; i++) {
            assertThat(jwtService.extractEmailIfValid(tokenV1)).isEqualTo("alice@example.com");
            clock.advance(Duration.ofSeconds(5));
        }
        assertThat(serverHits.get()).isEqualTo(1);

        // Rotate JWKS server to ONLY v2 (v1 manually revoked).
        jwksBody.set(buildJwksJson(Map.of("ed25519-v2", (EdECPublicKey) kpV2.getPublic())));

        // Still before 5m TTL -> v1 still served from cache.
        assertThat(jwtService.extractEmailIfValid(tokenV1)).isEqualTo("alice@example.com");
        assertThat(serverHits.get()).isEqualTo(1);

        // Advance past 5m TTL -> refetch occurs, v1 is evicted, v2 is accepted.
        clock.advance(Duration.ofMinutes(2));
        assertThat(jwtService.extractEmailIfValid(tokenV1)).isNull();
        assertThat(jwtService.extractEmailIfValid(tokenV2)).isEqualTo("bob@example.com");
        assertThat(serverHits.get()).isEqualTo(2);
    }

    @Test
    void rateLimitsRefetchesOnUnknownKidFloodAndRefetchesAfterCooldown() throws IOException {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-20T00:00:00Z"));
        JwtService jwtService = newEdDsaJwtService(clock, Duration.ofMinutes(5), Duration.ofSeconds(30));

        String tokenV1 = signEdDsa(kpV1, "ed25519-v1", "alice@example.com", 3600);
        assertThat(jwtService.extractEmailIfValid(tokenV1)).isEqualTo("alice@example.com");
        assertThat(serverHits.get()).isEqualTo(1);

        // Flood of 100 tokens with random unknown kids within cooldown window -> ZERO extra fetches!
        for (int i = 0; i < 100; i++) {
            String bogus = signEdDsa(kpV2, "attacker-kid-" + i, "mallory@example.com", 3600);
            assertThat(jwtService.extractEmailIfValid(bogus)).isNull();
        }
        assertThat(serverHits.get()).isEqualTo(1);

        // Advance past 30s min-refetch-interval -> newly rotated v2 key IS fetched cleanly!
        jwksBody.set(buildJwksJson(Map.of(
                "ed25519-v1", (EdECPublicKey) kpV1.getPublic(),
                "ed25519-v2", (EdECPublicKey) kpV2.getPublic()
        )));
        clock.advance(Duration.ofSeconds(31));

        String tokenV2 = signEdDsa(kpV2, "ed25519-v2", "bob@example.com", 3600);
        assertThat(jwtService.extractEmailIfValid(tokenV2)).isEqualTo("bob@example.com");
        assertThat(jwtService.extractEmailIfValid(tokenV1)).isEqualTo("alice@example.com");
        assertThat(serverHits.get()).isEqualTo(2);
    }

    @Test
    void singleFlightPreventsConcurrentCacheMissStampedeAndRetainsStaleKeysOnError() throws Exception {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-20T00:00:00Z"));
        JwksKeyCache cache = new JwksKeyCache(
                jwksUri,
                Duration.ofMinutes(5),
                Duration.ofSeconds(30),
                Duration.ofSeconds(2),
                Duration.ofSeconds(2),
                objectMapper,
                clock
        );

        int threads = 20;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    assertThat(cache.getKey("ed25519-v1")).isPresent();
                    return null;
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> f : futures) {
                f.get(5, TimeUnit.SECONDS);
            }
        }
        assertThat(serverHits.get()).isEqualTo(1);
        assertThat(cache.getFetchCount()).isEqualTo(1);

        // Simulate JWKS endpoint returning HTTP 500 after TTL expires: retains stale key & respects cooldown
        jwksStatus.set(500);
        clock.advance(Duration.ofMinutes(6));
        assertThat(cache.getKey("ed25519-v1")).isPresent();
        assertThat(serverHits.get()).isEqualTo(2);
        // Immediate retry within cooldown does NOT hit server again
        assertThat(cache.getKey("unknown-kid")).isEmpty();
        assertThat(serverHits.get()).isEqualTo(2);
    }

    @Test
    void rejectsAlgorithmConfusionAndMissingKidInEdDsaMode() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-20T00:00:00Z"));
        JwtService jwtService = newEdDsaJwtService(clock, Duration.ofMinutes(5), Duration.ofSeconds(30));

        String hs256Token = Jwts.builder()
                .header().keyId("ed25519-v1").and()
                .subject("mallory@example.com")
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(300)))
                .signWith(Keys.hmacShaKeyFor("fake-secret-key-at-least-32-bytes-long".getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256)
                .compact();
        String noKidToken = Jwts.builder()
                .subject("mallory@example.com")
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(300)))
                .signWith((EdECPrivateKey) kpV1.getPrivate(), Jwts.SIG.EdDSA)
                .compact();

        assertThat(jwtService.extractEmailIfValid(hs256Token)).isNull();
        assertThat(jwtService.extractEmailIfValid(noKidToken)).isNull();
        assertThat(serverHits.get()).isZero();
    }

    private JwtService newEdDsaJwtService(Clock clock, Duration ttl, Duration minRefetch) {
        JwtProperties props = new JwtProperties();
        props.setAlgorithm("EdDSA");
        props.getJwks().setUri(jwksUri.toString());
        props.getJwks().setCacheTtl(ttl);
        props.getJwks().setMinRefetchInterval(minRefetch);
        return new JwtService(props, clock, objectMapper);
    }

    private String buildJwksJson(Map<String, EdECPublicKey> keys) throws IOException {
        List<Map<String, Object>> jwks = new ArrayList<>();
        for (Map.Entry<String, EdECPublicKey> entry : keys.entrySet()) {
            byte[] encoded = entry.getValue().getEncoded();
            byte[] rawX = Arrays.copyOfRange(encoded, encoded.length - 32, encoded.length);
            Map<String, Object> jwk = new LinkedHashMap<>();
            jwk.put("kty", "OKP");
            jwk.put("crv", "Ed25519");
            jwk.put("kid", entry.getKey());
            jwk.put("use", "sig");
            jwk.put("alg", "EdDSA");
            jwk.put("x", Base64.getUrlEncoder().withoutPadding().encodeToString(rawX));
            jwks.add(jwk);
        }
        return objectMapper.writeValueAsString(Map.of("keys", jwks));
    }

    private static String signEdDsa(KeyPair kp, String kid, String email, long offsetSeconds) {
        return Jwts.builder()
                .header().keyId(kid).and()
                .subject(email)
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(offsetSeconds)))
                .signWith((EdECPrivateKey) kp.getPrivate(), Jwts.SIG.EdDSA)
                .compact();
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant initial) {
            this.current = initial;
        }

        void advance(Duration delta) {
            this.current = this.current.plus(delta);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
