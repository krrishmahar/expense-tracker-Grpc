package com.krrish.expensetracker.profile_service.security;

import com.krrish.expensetracker.profile_service.config.JwtProperties;
import com.krrish.expensetracker.profile_service.entity.ProfileEntity;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Header;
import io.jsonwebtoken.JwsHeader;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.UnsupportedJwtException;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Issues and verifies HMAC-SHA256 JWT tokens for authenticated profiles,
 * supporting zero-downtime key rotation via {@code kid} headers and a verification keyring.
 */
@Slf4j
@Service
public class JwtService {

    private static final int MIN_SECRET_BYTES = 32;

    private final JwtProperties properties;
    private final String activeKeyId;
    private final SecretKey signingKey;
    private final Map<String, SecretKey> verificationKeys;
    private final JwtParser kidJwtParser;

    public JwtService(JwtProperties properties) {
        this.properties = properties;
        this.activeKeyId = requireNonBlank(properties.getActiveKeyId(), "app.jwt.active-key-id must not be blank");
        Map<String, SecretKey> keys = buildVerificationKeys(properties, this.activeKeyId);
        SecretKey active = keys.get(this.activeKeyId);
        if (active == null) {
            throw new IllegalStateException(
                    "No JWT signing secret configured for active key id '" + this.activeKeyId
                            + "'; set app.jwt.secret or app.jwt.keys." + this.activeKeyId
            );
        }
        this.signingKey = active;
        this.verificationKeys = Collections.unmodifiableMap(keys);
        this.kidJwtParser = Jwts.parser()
                .keyLocator(this::locateVerificationKey)
                .build();
    }

    public String getActiveKeyId() {
        return activeKeyId;
    }

    public Set<String> getVerificationKeyIds() {
        return verificationKeys.keySet();
    }

    /**
     * Generates a signed JWT tagged with the active {@code kid} header along with its timestamps.
     */
    public TokenDetails generateToken(ProfileEntity profile) {
        Instant issuedAt = Instant.now();
        Instant expiredAt = issuedAt.plusMillis(properties.getExpirationMs());

        String token = Jwts.builder()
                .header().keyId(activeKeyId).and()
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
        if (token == null || token.isBlank()) {
            return null;
        }
        try {
            Claims claims = kidJwtParser.parseSignedClaims(token).getPayload();
            return extractSubjectIfNotExpired(claims);
        } catch (MissingKeyIdException ex) {
            return extractEmailFromLegacyToken(token);
        } catch (JwtException | IllegalArgumentException ex) {
            log.debug("Rejected JWT: {}", ex.getMessage());
            return null;
        }
    }

    private String extractEmailFromLegacyToken(String token) {
        for (SecretKey candidate : verificationKeys.values()) {
            try {
                Claims claims = Jwts.parser()
                        .verifyWith(candidate)
                        .build()
                        .parseSignedClaims(token)
                        .getPayload();
                return extractSubjectIfNotExpired(claims);
            } catch (JwtException | IllegalArgumentException ignored) {
                // Try the next configured verification key for legacy kid-less tokens.
            }
        }
        return null;
    }

    private Key locateVerificationKey(Header header) {
        if (!(header instanceof JwsHeader jwsHeader)) {
            throw new UnsupportedJwtException("Expected signed JWS header");
        }
        String kid = jwsHeader.getKeyId();
        if (kid == null || kid.isBlank()) {
            throw MissingKeyIdException.INSTANCE;
        }
        SecretKey key = verificationKeys.get(kid);
        if (key == null) {
            throw new UnsupportedJwtException("Unknown JWT key id: " + kid);
        }
        return key;
    }

    private static String extractSubjectIfNotExpired(Claims claims) {
        Date expiration = claims.getExpiration();
        if (expiration != null && expiration.before(new Date())) {
            return null;
        }
        return claims.getSubject();
    }

    private static Map<String, SecretKey> buildVerificationKeys(JwtProperties properties, String activeKeyId) {
        Map<String, SecretKey> resolved = new LinkedHashMap<>();

        String activeSecret = properties.getSecret();
        if (activeSecret != null && !activeSecret.isEmpty()) {
            putKey(resolved, activeKeyId, toSecretKey(activeSecret, "app.jwt.secret"));
        }

        if (properties.getKeys() != null) {
            for (Map.Entry<String, String> entry : properties.getKeys().entrySet()) {
                String kid = requireNonBlank(entry.getKey(), "app.jwt.keys contains a blank key id");
                SecretKey key = toSecretKey(entry.getValue(), "app.jwt.keys." + kid);
                putKey(resolved, kid, key);
            }
        }

        String previousKeys = properties.getPreviousKeys();
        if (previousKeys != null && !previousKeys.isBlank()) {
            for (String rawEntry : previousKeys.split(",")) {
                String entry = rawEntry.trim();
                if (entry.isEmpty()) {
                    continue;
                }
                int separator = entry.indexOf(':');
                if (separator <= 0 || separator == entry.length() - 1) {
                    throw new IllegalStateException(
                            "app.jwt.previous-keys entries must use 'kid:secret' format"
                    );
                }
                String kid = requireNonBlank(entry.substring(0, separator), "app.jwt.previous-keys contains a blank key id");
                String secret = entry.substring(separator + 1);
                putKey(resolved, kid, toSecretKey(secret, "app.jwt.previous-keys[" + kid + "]"));
            }
        }

        return resolved;
    }

    private static void putKey(Map<String, SecretKey> target, String kid, SecretKey candidate) {
        SecretKey existing = target.get(kid);
        if (existing != null && !MessageDigest.isEqual(existing.getEncoded(), candidate.getEncoded())) {
            throw new IllegalStateException("Conflicting JWT secrets configured for key id '" + kid + "'");
        }
        target.putIfAbsent(kid, candidate);
    }

    private static SecretKey toSecretKey(String secret, String propertyName) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(propertyName + " must be at least 32 bytes for HS256");
        }
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    private static String requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(message);
        }
        return value.trim();
    }

    public record TokenDetails(String token, Instant issuedAt, Instant expiredAt) {
    }

    private static final class MissingKeyIdException extends JwtException {
        private static final MissingKeyIdException INSTANCE = new MissingKeyIdException();

        private MissingKeyIdException() {
            super("JWT missing kid header");
        }

        @Override
        public synchronized Throwable fillInStackTrace() {
            return this;
        }
    }
}
