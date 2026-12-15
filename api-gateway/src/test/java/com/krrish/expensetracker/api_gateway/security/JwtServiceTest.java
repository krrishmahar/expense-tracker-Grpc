package com.krrish.expensetracker.api_gateway.security;

import com.krrish.expensetracker.api_gateway.config.JwtProperties;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

class JwtServiceTest {

    private static final String SECRET = "test-jwt-secret-key-at-least-32-bytes-long";

    @Test
    void extractsEmailFromValidTokenAndRejectsInvalidOrExpired() {
        JwtProperties props = new JwtProperties();
        props.setSecret(SECRET);
        JwtService jwtService = new JwtService(props);

        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        String validToken = Jwts.builder()
                .subject("alice@example.com")
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(300)))
                .signWith(key)
                .compact();

        String expiredToken = Jwts.builder()
                .subject("alice@example.com")
                .issuedAt(new Date(System.currentTimeMillis() - 10_000))
                .expiration(new Date(System.currentTimeMillis() - 5_000))
                .signWith(key)
                .compact();

        assertThat(jwtService.extractEmailIfValid(validToken)).isEqualTo("alice@example.com");
        assertThat(jwtService.extractEmailIfValid(expiredToken)).isNull();
        assertThat(jwtService.extractEmailIfValid("invalid.jwt.token")).isNull();
    }
}
