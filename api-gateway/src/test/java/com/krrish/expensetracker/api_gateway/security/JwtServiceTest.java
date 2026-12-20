package com.krrish.expensetracker.api_gateway.security;

import com.krrish.expensetracker.api_gateway.config.JwtProperties;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET_V1 = "test-jwt-secret-key-v1-at-least-32-bytes";
    private static final String SECRET_V2 = "test-jwt-secret-key-v2-at-least-32-bytes";
    private static final String SECRET_V3 = "test-jwt-secret-key-v3:with-colon-32bytes";

    @Test
    void extractsEmailFromValidTokenAndRejectsInvalidOrExpired() {
        JwtProperties props = new JwtProperties();
        props.setSecret(SECRET_V1);
        JwtService jwtService = new JwtService(props);

        String validToken = signToken(SECRET_V1, "v1", "alice@example.com", 300);
        String legacyToken = signToken(SECRET_V1, null, "alice@example.com", 300);
        String expiredToken = signToken(SECRET_V1, "v1", "alice@example.com", -5);

        assertThat(jwtService.getActiveKeyId()).isEqualTo("v1");
        assertThat(jwtService.extractEmailIfValid(validToken)).isEqualTo("alice@example.com");
        assertThat(jwtService.extractEmailIfValid(legacyToken)).isEqualTo("alice@example.com");
        assertThat(jwtService.extractEmailIfValid(expiredToken)).isNull();
        assertThat(jwtService.extractEmailIfValid("invalid.jwt.token")).isNull();
        assertThat(jwtService.extractEmailIfValid("")).isNull();
    }

    @Test
    void verifiesActiveAndPreviousKeysDuringRotationAndRejectsRetiredOrUnknownKid() {
        JwtProperties duringRotation = new JwtProperties();
        duringRotation.setActiveKeyId("v2");
        duringRotation.setSecret(SECRET_V2);
        duringRotation.setPreviousKeys("v1:" + SECRET_V1 + ", v3:" + SECRET_V3);
        JwtService rotatingVerifier = new JwtService(duringRotation);

        String tokenV1 = signToken(SECRET_V1, "v1", "alice@example.com", 300);
        String tokenV2 = signToken(SECRET_V2, "v2", "bob@example.com", 300);
        String tokenV3 = signToken(SECRET_V3, "v3", "carol@example.com", 300);
        String legacyV1 = signToken(SECRET_V1, null, "legacy@example.com", 300);
        String unknownKidWithValidSecret = signToken(SECRET_V2, "unknown-kid", "mallory@example.com", 300);
        String wrongKeyForKid = signToken(SECRET_V1, "v2", "mallory@example.com", 300);

        assertThat(rotatingVerifier.getVerificationKeyIds()).containsExactly("v2", "v1", "v3");
        assertThat(rotatingVerifier.extractEmailIfValid(tokenV1)).isEqualTo("alice@example.com");
        assertThat(rotatingVerifier.extractEmailIfValid(tokenV2)).isEqualTo("bob@example.com");
        assertThat(rotatingVerifier.extractEmailIfValid(tokenV3)).isEqualTo("carol@example.com");
        assertThat(rotatingVerifier.extractEmailIfValid(legacyV1)).isEqualTo("legacy@example.com");
        assertThat(rotatingVerifier.extractEmailIfValid(unknownKidWithValidSecret)).isNull();
        assertThat(rotatingVerifier.extractEmailIfValid(wrongKeyForKid)).isNull();

        JwtProperties afterRotation = new JwtProperties();
        afterRotation.setActiveKeyId("v2");
        afterRotation.setSecret(SECRET_V2);
        JwtService postRotationVerifier = new JwtService(afterRotation);

        assertThat(postRotationVerifier.extractEmailIfValid(tokenV2)).isEqualTo("bob@example.com");
        assertThat(postRotationVerifier.extractEmailIfValid(tokenV1)).isNull();
        assertThat(postRotationVerifier.extractEmailIfValid(legacyV1)).isNull();
    }

    @Test
    void supportsStructuredKeysMapWithoutLegacySecretProperty() {
        JwtProperties props = new JwtProperties();
        props.setActiveKeyId("k2");
        props.setKeys(Map.of("k2", SECRET_V2, "k1", SECRET_V1));
        JwtService jwtService = new JwtService(props);

        assertThat(jwtService.extractEmailIfValid(signToken(SECRET_V2, "k2", "alice@example.com", 300)))
                .isEqualTo("alice@example.com");
        assertThat(jwtService.extractEmailIfValid(signToken(SECRET_V1, "k1", "bob@example.com", 300)))
                .isEqualTo("bob@example.com");
    }

    @Test
    void rejectsInvalidKeyRotationConfigurationOnStartup() {
        JwtProperties missingActive = new JwtProperties();
        missingActive.setActiveKeyId("v2");
        missingActive.setKeys(Map.of("v1", SECRET_V1));
        assertThatThrownBy(() -> new JwtService(missingActive))
                .isInstanceOf(IllegalStateException.class);

        JwtProperties malformedPrevious = new JwtProperties();
        malformedPrevious.setSecret(SECRET_V1);
        malformedPrevious.setPreviousKeys("missing-colon-entry");
        assertThatThrownBy(() -> new JwtService(malformedPrevious))
                .isInstanceOf(IllegalStateException.class);

        JwtProperties shortPrevious = new JwtProperties();
        shortPrevious.setSecret(SECRET_V1);
        shortPrevious.setPreviousKeys("v0:too-short");
        assertThatThrownBy(() -> new JwtService(shortPrevious))
                .isInstanceOf(IllegalStateException.class);

        JwtProperties conflictingKid = new JwtProperties();
        conflictingKid.setActiveKeyId("v1");
        conflictingKid.setSecret(SECRET_V1);
        conflictingKid.setPreviousKeys("v1:" + SECRET_V2);
        assertThatThrownBy(() -> new JwtService(conflictingKid))
                .isInstanceOf(IllegalStateException.class);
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
