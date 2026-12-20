package com.krrish.expensetracker.profile_service.security;

import com.krrish.expensetracker.profile_service.config.JwtProperties;
import com.krrish.expensetracker.profile_service.entity.ProfileEntity;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET_V1 = "test-jwt-secret-key-v1-at-least-32-bytes";
    private static final String SECRET_V2 = "test-jwt-secret-key-v2-at-least-32-bytes";

    @Test
    void generateAndValidateTokenIncludesActiveKeyId() {
        JwtProperties props = new JwtProperties();
        props.setActiveKeyId("v1");
        props.setSecret(SECRET_V1);
        props.setExpirationMs(60_000L);
        JwtService jwtService = new JwtService(props);

        ProfileEntity profile = testProfile("alice@example.com");

        JwtService.TokenDetails details = jwtService.generateToken(profile);
        assertThat(details.token()).isNotBlank();
        assertThat(details.expiredAt()).isAfter(details.issuedAt());
        assertThat(decodeHeader(details.token())).contains("\"kid\":\"v1\"");
        assertThat(jwtService.extractEmailIfValid(details.token())).isEqualTo("alice@example.com");
    }

    @Test
    void rotatesSigningKeysZeroDowntimeAndRejectsRetiredOrUnknownKids() {
        JwtProperties v1Props = new JwtProperties();
        v1Props.setActiveKeyId("v1");
        v1Props.setSecret(SECRET_V1);
        v1Props.setExpirationMs(60_000L);
        JwtService v1Service = new JwtService(v1Props);

        String v1Token = v1Service.generateToken(testProfile("alice@example.com")).token();
        String legacyNoKidToken = Jwts.builder()
                .subject("legacy@example.com")
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor(SECRET_V1.getBytes(StandardCharsets.UTF_8)))
                .compact();

        JwtProperties overlapProps = new JwtProperties();
        overlapProps.setActiveKeyId("v2");
        overlapProps.setSecret(SECRET_V2);
        overlapProps.setPreviousKeys("v1:" + SECRET_V1);
        overlapProps.setExpirationMs(60_000L);
        JwtService overlapService = new JwtService(overlapProps);

        String v2Token = overlapService.generateToken(testProfile("bob@example.com")).token();
        assertThat(decodeHeader(v2Token)).contains("\"kid\":\"v2\"");
        assertThat(overlapService.getVerificationKeyIds()).containsExactly("v2", "v1");
        assertThat(overlapService.extractEmailIfValid(v1Token)).isEqualTo("alice@example.com");
        assertThat(overlapService.extractEmailIfValid(v2Token)).isEqualTo("bob@example.com");
        assertThat(overlapService.extractEmailIfValid(legacyNoKidToken)).isEqualTo("legacy@example.com");

        String unknownKidToken = Jwts.builder()
                .header().keyId("v99").and()
                .subject("mallory@example.com")
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor(SECRET_V2.getBytes(StandardCharsets.UTF_8)))
                .compact();
        assertThat(overlapService.extractEmailIfValid(unknownKidToken)).isNull();

        JwtProperties retiredV1Props = new JwtProperties();
        retiredV1Props.setActiveKeyId("v2");
        retiredV1Props.setKeys(Map.of("v2", SECRET_V2));
        retiredV1Props.setExpirationMs(60_000L);
        JwtService retiredV1Service = new JwtService(retiredV1Props);

        assertThat(retiredV1Service.extractEmailIfValid(v2Token)).isEqualTo("bob@example.com");
        assertThat(retiredV1Service.extractEmailIfValid(v1Token)).isNull();
        assertThat(retiredV1Service.extractEmailIfValid(legacyNoKidToken)).isNull();
    }

    @Test
    void tamperedOrExpiredTokenReturnsNull() {
        JwtProperties props = new JwtProperties();
        props.setSecret(SECRET_V1);
        props.setExpirationMs(60_000L);
        JwtService jwtService = new JwtService(props);

        assertThat(jwtService.extractEmailIfValid("not.a.valid.jwt")).isNull();

        JwtProperties expiredProps = new JwtProperties();
        expiredProps.setSecret(SECRET_V1);
        expiredProps.setExpirationMs(-1_000L);
        JwtService expiredIssuer = new JwtService(expiredProps);

        String expiredToken = expiredIssuer.generateToken(testProfile("alice@example.com")).token();
        assertThat(jwtService.extractEmailIfValid(expiredToken)).isNull();
    }

    @Test
    void invalidConfigurationThrowsOnStartup() {
        JwtProperties shortSecret = new JwtProperties();
        shortSecret.setSecret("too-short");
        assertThatThrownBy(() -> new JwtService(shortSecret))
                .isInstanceOf(IllegalStateException.class);

        JwtProperties missingActive = new JwtProperties();
        missingActive.setActiveKeyId("v2");
        missingActive.setKeys(Map.of("v1", SECRET_V1));
        assertThatThrownBy(() -> new JwtService(missingActive))
                .isInstanceOf(IllegalStateException.class);

        JwtProperties conflictingKid = new JwtProperties();
        conflictingKid.setActiveKeyId("v1");
        conflictingKid.setSecret(SECRET_V1);
        conflictingKid.setPreviousKeys("v1:" + SECRET_V2);
        assertThatThrownBy(() -> new JwtService(conflictingKid))
                .isInstanceOf(IllegalStateException.class);
    }

    private static ProfileEntity testProfile(String email) {
        return ProfileEntity.builder()
                .id(UUID.randomUUID())
                .fullName("Test User")
                .email(email)
                .passwordHash("hash")
                .createdAt(Instant.now())
                .isActive(true)
                .build();
    }

    private static String decodeHeader(String jwt) {
        String encodedHeader = jwt.split("\\.")[0];
        return new String(Base64.getUrlDecoder().decode(encodedHeader), StandardCharsets.UTF_8);
    }
}
