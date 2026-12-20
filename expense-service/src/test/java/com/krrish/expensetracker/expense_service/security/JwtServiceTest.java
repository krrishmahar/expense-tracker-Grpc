package com.krrish.expensetracker.expense_service.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krrish.expensetracker.expense_service.config.JwtProperties;
import com.sun.net.httpserver.HttpServer;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.EdECPrivateKey;
import java.security.interfaces.EdECPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET_V1 = "test-jwt-secret-key-v1-at-least-32-bytes";
    private static final String SECRET_V2 = "test-jwt-secret-key-v2-at-least-32-bytes";

    @Test
    void verifiesActivePreviousAndLegacyTokensAndRejectsUnknownOrRetiredKeys() {
        JwtProperties duringRotation = new JwtProperties();
        duringRotation.setActiveKeyId("v2");
        duringRotation.setSecret(SECRET_V2);
        duringRotation.setPreviousKeys("v1:" + SECRET_V1);
        JwtService rotatingService = new JwtService(duringRotation);

        String tokenV1 = signToken(SECRET_V1, "v1", "alice@example.com", 300);
        String tokenV2 = signToken(SECRET_V2, "v2", "bob@example.com", 300);
        String legacyV1 = signToken(SECRET_V1, null, "legacy@example.com", 300);
        String expiredV2 = signToken(SECRET_V2, "v2", "bob@example.com", -5);
        String unknownKid = signToken(SECRET_V2, "unknown", "mallory@example.com", 300);

        assertThat(rotatingService.getActiveKeyId()).isEqualTo("v2");
        assertThat(rotatingService.getVerificationKeyIds()).containsExactly("v2", "v1");
        assertThat(rotatingService.extractEmailIfValid(tokenV1)).isEqualTo("alice@example.com");
        assertThat(rotatingService.extractEmailIfValid(tokenV2)).isEqualTo("bob@example.com");
        assertThat(rotatingService.extractEmailIfValid(legacyV1)).isEqualTo("legacy@example.com");
        assertThat(rotatingService.extractEmailIfValid(expiredV2)).isNull();
        assertThat(rotatingService.extractEmailIfValid(unknownKid)).isNull();
        assertThat(rotatingService.extractEmailIfValid("invalid.jwt.token")).isNull();

        JwtProperties afterRotation = new JwtProperties();
        afterRotation.setActiveKeyId("v2");
        afterRotation.setKeys(Map.of("v2", SECRET_V2));
        JwtService postRotationService = new JwtService(afterRotation);

        assertThat(postRotationService.extractEmailIfValid(tokenV2)).isEqualTo("bob@example.com");
        assertThat(postRotationService.extractEmailIfValid(tokenV1)).isNull();
    }

    @Test
    void verifiesEdDsaTokensViaCachedJwksWithMissRateLimiting() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("Ed25519");
        KeyPair kpV1 = gen.generateKeyPair();
        KeyPair kpV2 = gen.generateKeyPair();
        ObjectMapper mapper = new ObjectMapper();
        AtomicInteger hits = new AtomicInteger();
        AtomicReference<String> body = new AtomicReference<>(jwksJson(mapper, "ed25519-v1", (EdECPublicKey) kpV1.getPublic()));

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/.well-known/jwks.json", ex -> {
            hits.incrementAndGet();
            byte[] bytes = body.get().getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        server.start();
        try {
            JwtProperties props = new JwtProperties();
            props.setAlgorithm("EdDSA");
            props.getJwks().setUri("http://127.0.0.1:" + server.getAddress().getPort() + "/.well-known/jwks.json");
            props.getJwks().setCacheTtl(Duration.ofMinutes(5));
            props.getJwks().setMinRefetchInterval(Duration.ofSeconds(30));
            JwtService jwtService = new JwtService(props, Clock.systemUTC(), mapper);

            String validV1 = Jwts.builder()
                    .header().keyId("ed25519-v1").and()
                    .subject("alice@example.com")
                    .issuedAt(new Date())
                    .expiration(Date.from(Instant.now().plusSeconds(300)))
                    .signWith((EdECPrivateKey) kpV1.getPrivate(), Jwts.SIG.EdDSA)
                    .compact();
            assertThat(jwtService.extractEmailIfValid(validV1)).isEqualTo("alice@example.com");
            assertThat(jwtService.extractEmailIfValid(validV1)).isEqualTo("alice@example.com");
            assertThat(hits.get()).isEqualTo(1);

            // Unknown kid flood within cooldown must not trigger extra JWKS fetches
            for (int i = 0; i < 20; i++) {
                String unknown = Jwts.builder()
                        .header().keyId("unknown-" + i).and()
                        .subject("mallory@example.com")
                        .issuedAt(new Date())
                        .expiration(Date.from(Instant.now().plusSeconds(300)))
                        .signWith((EdECPrivateKey) kpV2.getPrivate(), Jwts.SIG.EdDSA)
                        .compact();
                assertThat(jwtService.extractEmailIfValid(unknown)).isNull();
            }
            assertThat(hits.get()).isEqualTo(1);

            // Reject HS256 algorithm confusion
            assertThat(jwtService.extractEmailIfValid(signToken(SECRET_V1, "ed25519-v1", "mallory@example.com", 300))).isNull();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsInvalidConfigurationOnStartup() {
        JwtProperties shortSecret = new JwtProperties();
        shortSecret.setSecret("too-short");
        assertThatThrownBy(() -> new JwtService(shortSecret))
                .isInstanceOf(IllegalStateException.class);

        JwtProperties missingActive = new JwtProperties();
        missingActive.setActiveKeyId("v2");
        missingActive.setKeys(Map.of("v1", SECRET_V1));
        assertThatThrownBy(() -> new JwtService(missingActive))
                .isInstanceOf(IllegalStateException.class);

        JwtProperties malformedPrevious = new JwtProperties();
        malformedPrevious.setSecret(SECRET_V1);
        malformedPrevious.setPreviousKeys("no-colon-here");
        assertThatThrownBy(() -> new JwtService(malformedPrevious))
                .isInstanceOf(IllegalStateException.class);

        JwtProperties missingEddsaSource = new JwtProperties();
        missingEddsaSource.setAlgorithm("EdDSA");
        assertThatThrownBy(() -> new JwtService(missingEddsaSource))
                .isInstanceOf(IllegalStateException.class);
    }

    private static String jwksJson(ObjectMapper mapper, String kid, EdECPublicKey pub) throws Exception {
        byte[] encoded = pub.getEncoded();
        byte[] rawX = Arrays.copyOfRange(encoded, encoded.length - 32, encoded.length);
        Map<String, Object> jwk = new LinkedHashMap<>();
        jwk.put("kty", "OKP");
        jwk.put("crv", "Ed25519");
        jwk.put("kid", kid);
        jwk.put("use", "sig");
        jwk.put("alg", "EdDSA");
        jwk.put("x", Base64.getUrlEncoder().withoutPadding().encodeToString(rawX));
        return mapper.writeValueAsString(Map.of("keys", List.of(jwk)));
    }

    private static String signToken(String secret, String kid, String email, long offsetSeconds) {
        SecretKey key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        var builder = Jwts.builder()
                .subject(email)
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(offsetSeconds)))
                .signWith(key);
        if (kid != null) {
            builder.header().keyId(kid);
        }
        return builder.compact();
    }
}
