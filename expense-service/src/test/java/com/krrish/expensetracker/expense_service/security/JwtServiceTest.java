package com.krrish.expensetracker.expense_service.security;

import com.krrish.expensetracker.expense_service.config.JwtProperties;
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
