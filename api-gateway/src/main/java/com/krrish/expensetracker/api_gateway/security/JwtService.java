package com.krrish.expensetracker.api_gateway.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krrish.expensetracker.api_gateway.config.JwtProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Header;
import io.jsonwebtoken.JwsHeader;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.UnsupportedJwtException;
import io.jsonwebtoken.security.Keys;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.time.Clock;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Verifies Bearer JWT signatures and expirations at the API gateway edge.
 * Supports asymmetric EdDSA (Ed25519) via cached JWKS (with cache-miss refetch rate limiting)
 * as well as legacy HS256 with {@code kid} keyring rotation.
 */
@Slf4j
@Service
public class JwtService {

    private static final int MIN_SECRET_BYTES = 32;
    private static final String ALG_EDDSA = "EdDSA";
    private static final String ALG_HS256 = "HS256";

    private final String algorithm;
    @Getter
    private final String activeKeyId;
    private final Map<String, SecretKey> hs256Keys;
    private final Map<String, PublicKey> staticEdDsaKeys;
    @Getter
    private final JwksKeyCache jwksKeyCache;
    private final JwtParser kidJwtParser;

    @Autowired
    public JwtService(JwtProperties properties) {
        this(properties, Clock.systemUTC(), new ObjectMapper());
    }

    public JwtService(JwtProperties properties, Clock clock, ObjectMapper objectMapper) {
        this.algorithm = normalizeAlgorithm(properties.getAlgorithm());
        this.activeKeyId = requireNonBlank(properties.getActiveKeyId(), "app.jwt.active-key-id must not be blank");

        if (ALG_EDDSA.equals(this.algorithm)) {
            this.hs256Keys = Map.of();
            this.staticEdDsaKeys = Collections.unmodifiableMap(loadStaticEdDsaKeys(properties));
            String jwksUri = properties.getJwks() != null ? properties.getJwks().getUri() : null;
            if (jwksUri != null && !jwksUri.isBlank()) {
                var jwks = properties.getJwks();
                this.jwksKeyCache = new JwksKeyCache(
                        URI.create(jwksUri.trim()),
                        jwks.getCacheTtl(),
                        jwks.getMinRefetchInterval(),
                        jwks.getConnectTimeout(),
                        jwks.getRequestTimeout(),
                        objectMapper,
                        clock
                );
            } else {
                this.jwksKeyCache = null;
            }
            if (this.jwksKeyCache == null && this.staticEdDsaKeys.isEmpty()) {
                throw new IllegalStateException(
                        "EdDSA mode requires app.jwt.jwks.uri or at least one key in app.jwt.eddsa-public-keys"
                );
            }
            this.kidJwtParser = Jwts.parser()
                    .keyLocator(this::locateEdDsaKey)
                    .build();
            log.info("Initialized JWT verifier: algorithm=EdDSA, jwksUri={}, staticKeys={}",
                    jwksUri, this.staticEdDsaKeys.keySet());
        } else {
            Map<String, SecretKey> keys = buildHs256Keys(properties, this.activeKeyId);
            if (!keys.containsKey(this.activeKeyId)) {
                throw new IllegalStateException(
                        "No JWT signing secret configured for active key id '" + this.activeKeyId
                                + "'; set app.jwt.secret or app.jwt.keys." + this.activeKeyId
                );
            }
            this.hs256Keys = Collections.unmodifiableMap(keys);
            this.staticEdDsaKeys = Map.of();
            this.jwksKeyCache = null;
            this.kidJwtParser = Jwts.parser()
                    .keyLocator(this::locateHs256Key)
                    .build();
            log.info("Initialized JWT verifier: algorithm=HS256, activeKeyId={}, verificationKeyIds={}",
                    this.activeKeyId, this.hs256Keys.keySet());
        }
    }

    public String getAlgorithm() {
        return algorithm;
    }

    public Set<String> getVerificationKeyIds() {
        if (ALG_EDDSA.equals(algorithm)) {
            Set<String> ids = new LinkedHashSet<>(staticEdDsaKeys.keySet());
            if (jwksKeyCache != null) {
                ids.addAll(jwksKeyCache.getCachedKeyIds());
            }
            return Collections.unmodifiableSet(ids);
        }
        return hs256Keys.keySet();
    }

    public String extractEmailIfValid(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        try {
            Claims claims = kidJwtParser.parseSignedClaims(token).getPayload();
            return extractSubjectIfNotExpired(claims);
        } catch (MissingKeyIdException ex) {
            if (ALG_EDDSA.equals(algorithm)) {
                log.debug("Rejected EdDSA JWT without kid header");
                return null;
            }
            return extractEmailFromLegacyHs256Token(token);
        } catch (JwtException | IllegalArgumentException ex) {
            log.debug("Rejected JWT: {}", ex.getMessage());
            return null;
        }
    }

    private String extractEmailFromLegacyHs256Token(String token) {
        for (SecretKey candidate : hs256Keys.values()) {
            try {
                Claims claims = Jwts.parser()
                        .verifyWith(candidate)
                        .build()
                        .parseSignedClaims(token)
                        .getPayload();
                return extractSubjectIfNotExpired(claims);
            } catch (JwtException | IllegalArgumentException ignored) {
                // Try the next configured verification key for legacy kid-less HS256 tokens.
            }
        }
        return null;
    }

    private Key locateEdDsaKey(Header header) {
        if (!(header instanceof JwsHeader jwsHeader)) {
            throw new UnsupportedJwtException("Expected signed JWS header");
        }
        String alg = jwsHeader.getAlgorithm();
        if (!ALG_EDDSA.equals(alg)) {
            throw new UnsupportedJwtException("Unexpected JWT alg '" + alg + "'; expected 'EdDSA'");
        }
        String kid = jwsHeader.getKeyId();
        if (kid == null || kid.isBlank()) {
            throw MissingKeyIdException.INSTANCE;
        }
        PublicKey staticKey = staticEdDsaKeys.get(kid);
        if (staticKey != null) {
            return staticKey;
        }
        if (jwksKeyCache != null) {
            return jwksKeyCache.getKey(kid)
                    .orElseThrow(() -> new UnsupportedJwtException("Unknown EdDSA JWT key id: " + kid));
        }
        throw new UnsupportedJwtException("Unknown EdDSA JWT key id: " + kid);
    }

    private Key locateHs256Key(Header header) {
        if (!(header instanceof JwsHeader jwsHeader)) {
            throw new UnsupportedJwtException("Expected signed JWS header");
        }
        String alg = jwsHeader.getAlgorithm();
        if (!ALG_HS256.equals(alg)) {
            throw new UnsupportedJwtException("Unexpected JWT alg '" + alg + "'; expected 'HS256'");
        }
        String kid = jwsHeader.getKeyId();
        if (kid == null || kid.isBlank()) {
            throw MissingKeyIdException.INSTANCE;
        }
        SecretKey key = hs256Keys.get(kid);
        if (key == null) {
            throw new UnsupportedJwtException("Unknown JWT key id: " + kid);
        }
        return key;
    }

    private static Map<String, PublicKey> loadStaticEdDsaKeys(JwtProperties properties) {
        Map<String, PublicKey> keys = new LinkedHashMap<>();
        if (properties.getEddsaPublicKeys() != null) {
            for (Map.Entry<String, String> entry : properties.getEddsaPublicKeys().entrySet()) {
                String kid = requireNonBlank(entry.getKey(), "app.jwt.eddsa-public-keys contains a blank key id");
                keys.put(kid, EdDsaKeyCodec.decodePublicKey(entry.getValue(), "app.jwt.eddsa-public-keys." + kid));
            }
        }
        return keys;
    }

    private static String extractSubjectIfNotExpired(Claims claims) {
        Date expiration = claims.getExpiration();
        if (expiration != null && expiration.before(new Date())) {
            return null;
        }
        return claims.getSubject();
    }

    private static Map<String, SecretKey> buildHs256Keys(JwtProperties properties, String activeKeyId) {
        Map<String, SecretKey> resolved = new LinkedHashMap<>();

        String activeSecret = properties.getSecret();
        if (activeSecret != null && !activeSecret.isEmpty()) {
            putKey(resolved, activeKeyId, toSecretKey(activeSecret, "app.jwt.secret"));
        }

        if (properties.getKeys() != null) {
            for (Map.Entry<String, String> entry : properties.getKeys().entrySet()) {
                String kid = requireNonBlank(entry.getKey(), "app.jwt.keys contains a blank key id");
                putKey(resolved, kid, toSecretKey(entry.getValue(), "app.jwt.keys." + kid));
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
                    throw new IllegalStateException("app.jwt.previous-keys entries must use 'kid:secret' format");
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

    private static String normalizeAlgorithm(String algorithm) {
        if (algorithm == null || algorithm.isBlank()) {
            return ALG_HS256;
        }
        String trimmed = algorithm.trim();
        if (ALG_EDDSA.equalsIgnoreCase(trimmed)) {
            return ALG_EDDSA;
        }
        if (ALG_HS256.equalsIgnoreCase(trimmed)) {
            return ALG_HS256;
        }
        throw new IllegalStateException("Unsupported app.jwt.algorithm '" + trimmed + "'; use EdDSA or HS256");
    }

    private static String requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(message);
        }
        return value.trim();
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
