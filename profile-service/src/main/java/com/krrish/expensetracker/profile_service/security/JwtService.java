package com.krrish.expensetracker.profile_service.security;

import com.krrish.expensetracker.profile_service.config.JwtProperties;
import com.krrish.expensetracker.profile_service.entity.ProfileEntity;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

/**
 * Issues and verifies HMAC-SHA256 JWT tokens for authenticated profiles.
 */
@Service
public class JwtService {

    private final JwtProperties properties;
    private final SecretKey signingKey;

    public JwtService(JwtProperties properties) {
        this.properties = properties;
        String secret = properties.getSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("app.jwt.secret must be at least 32 bytes for HS256");
        }
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Generates a signed JWT along with its issued and expiration timestamps.
     */
    public TokenDetails generateToken(ProfileEntity profile) {
        Instant issuedAt = Instant.now();
        Instant expiredAt = issuedAt.plusMillis(properties.getExpirationMs());

        String token = Jwts.builder()
                .subject(profile.getEmail())
                .claim("profileId", profile.getId().toString())
                .claim("fullName", profile.getFullName())
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(expiredAt))
                .signWith(signingKey)
                .compact();

        return new TokenDetails(token, issuedAt, expiredAt);
    }

    /**
     * Parses and validates a JWT signature and expiration, returning its email subject.
     */
    public String extractEmailIfValid(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            Date expiration = claims.getExpiration();
            if (expiration != null && expiration.before(new Date())) {
                return null;
            }
            return claims.getSubject();
        } catch (JwtException | IllegalArgumentException ex) {
            return null;
        }
    }

    public record TokenDetails(String token, Instant issuedAt, Instant expiredAt) {
    }
}
