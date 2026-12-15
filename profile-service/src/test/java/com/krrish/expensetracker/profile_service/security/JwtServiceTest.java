package com.krrish.expensetracker.profile_service.security;

import com.krrish.expensetracker.profile_service.config.JwtProperties;
import com.krrish.expensetracker.profile_service.entity.ProfileEntity;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET = "test-jwt-secret-key-at-least-32-bytes-long";

    @Test
    void generateAndValidateTokenSucceeds() {
        JwtProperties props = new JwtProperties();
        props.setSecret(SECRET);
        props.setExpirationMs(60_000L);
        JwtService jwtService = new JwtService(props);

        ProfileEntity profile = ProfileEntity.builder()
                .id(UUID.randomUUID())
                .fullName("Alice")
                .email("alice@example.com")
                .passwordHash("hash")
                .createdAt(Instant.now())
                .isActive(true)
                .build();

        JwtService.TokenDetails details = jwtService.generateToken(profile);
        assertThat(details.token()).isNotBlank();
        assertThat(details.expiredAt()).isAfter(details.issuedAt());
        assertThat(jwtService.extractEmailIfValid(details.token())).isEqualTo("alice@example.com");
    }

    @Test
    void tamperedOrExpiredTokenReturnsNull() {
        JwtProperties props = new JwtProperties();
        props.setSecret(SECRET);
        props.setExpirationMs(60_000L);
        JwtService jwtService = new JwtService(props);

        assertThat(jwtService.extractEmailIfValid("not.a.valid.jwt")).isNull();

        JwtProperties expiredProps = new JwtProperties();
        expiredProps.setSecret(SECRET);
        expiredProps.setExpirationMs(-1_000L);
        JwtService expiredIssuer = new JwtService(expiredProps);
        ProfileEntity profile = ProfileEntity.builder()
                .id(UUID.randomUUID())
                .fullName("Alice")
                .email("alice@example.com")
                .passwordHash("hash")
                .build();

        String expiredToken = expiredIssuer.generateToken(profile).token();
        assertThat(jwtService.extractEmailIfValid(expiredToken)).isNull();
    }

    @Test
    void shortSecretThrowsOnStartup() {
        JwtProperties props = new JwtProperties();
        props.setSecret("too-short");
        assertThatThrownBy(() -> new JwtService(props))
                .isInstanceOf(IllegalStateException.class);
    }
}
