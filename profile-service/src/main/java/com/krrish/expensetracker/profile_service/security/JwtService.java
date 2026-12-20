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
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Key;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.security.interfaces.EdECPrivateKey;
import java.security.interfaces.EdECPublicKey;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

/**
 * Issues and verifies JWT tokens using either asymmetric EdDSA (Ed25519) with JWKS publication
 * or legacy symmetric HS256. Supports zero-downtime key rotation via {@code kid} headers
 * and atomic hot reload on restart (or explicit {@link #reload()}).
 */
@Slf4j
@Service
public class JwtService {

    private static final int MIN_SECRET_BYTES = 32;
    private static final String ALG_EDDSA = "EdDSA";
    private static final String ALG_HS256 = "HS256";

    private final JwtProperties properties;
    private final AtomicReference<KeyRing> keyRingRef = new AtomicReference<>();

    public JwtService(JwtProperties properties) {
        this.properties = properties;
        reload();
    }

    /**
     * Atomically reloads active and previous signing/verification keys from configured properties or files.
     * Invoked on startup/restart and safe to call concurrently at runtime.
     */
    public synchronized void reload() {
        String activeKeyId = requireNonBlank(properties.getActiveKeyId(), "app.jwt.active-key-id must not be blank");
        String algorithm = normalizeAlgorithm(properties.getAlgorithm());

        KeyRing reloaded = ALG_EDDSA.equals(algorithm)
                ? buildEdDsaKeyRing(properties, activeKeyId)
                : buildHs256KeyRing(properties, activeKeyId);

        keyRingRef.set(reloaded);
        log.info("Loaded JWT keyring: algorithm={}, activeKeyId={}, verificationKeyIds={}",
                reloaded.algorithm(), reloaded.activeKeyId(), reloaded.verificationKeys().keySet());
    }

    public String getAlgorithm() {
        return keyRingRef.get().algorithm();
    }

    public String getActiveKeyId() {
        return keyRingRef.get().activeKeyId();
    }

    public Set<String> getVerificationKeyIds() {
        return keyRingRef.get().verificationKeys().keySet();
    }

    public long getJwksCacheMaxAgeSeconds() {
        return Math.max(0L, properties.getEddsa().getJwksCacheMaxAgeSeconds());
    }

    /**
     * Returns the public JWK Set ({@code {"keys": [...]}}) for {@code /.well-known/jwks.json}.
     * Symmetric HS256 secrets are never exposed.
     */
    public Map<String, Object> getJwks() {
        return Map.of("keys", keyRingRef.get().publicJwks());
    }

    /**
     * Generates a signed JWT tagged with the active {@code kid} header along with its timestamps.
     */
    public TokenDetails generateToken(ProfileEntity profile) {
        KeyRing ring = keyRingRef.get();
        Instant issuedAt = Instant.now();
        Instant expiredAt = issuedAt.plusMillis(properties.getExpirationMs());

        var builder = Jwts.builder()
                .header().keyId(ring.activeKeyId()).and()
                .subject(profile.getEmail())
                .claim("profileId", profile.getId().toString())
                .claim("fullName", profile.getFullName())
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(expiredAt));

        String token = ALG_EDDSA.equals(ring.algorithm())
                ? builder.signWith((EdECPrivateKey) ring.signingKey(), Jwts.SIG.EdDSA).compact()
                : builder.signWith((SecretKey) ring.signingKey(), Jwts.SIG.HS256).compact();

        return new TokenDetails(token, issuedAt, expiredAt);
    }

    /**
     * Parses and validates a JWT signature and expiration, returning its email subject.
     */
    public String extractEmailIfValid(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        KeyRing ring = keyRingRef.get();
        try {
            Claims claims = ring.kidJwtParser().parseSignedClaims(token).getPayload();
            return extractSubjectIfNotExpired(claims);
        } catch (MissingKeyIdException ex) {
            if (ALG_EDDSA.equals(ring.algorithm())) {
                log.debug("Rejected EdDSA JWT without kid header");
                return null;
            }
            return extractEmailFromLegacyHs256Token(token, ring);
        } catch (JwtException | IllegalArgumentException ex) {
            log.debug("Rejected JWT: {}", ex.getMessage());
            return null;
        }
    }

    private String extractEmailFromLegacyHs256Token(String token, KeyRing ring) {
        for (Key candidate : ring.verificationKeys().values()) {
            try {
                Claims claims = Jwts.parser()
                        .verifyWith((SecretKey) candidate)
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

    private KeyRing buildEdDsaKeyRing(JwtProperties props, String activeKeyId) {
        JwtProperties.EddsaProperties eddsa = props.getEddsa();
        String privPem = resolveKeyMaterial(eddsa.getPrivateKey(), eddsa.getPrivateKeyFile(), "app.jwt.eddsa.private-key-file");
        String pubPem = resolveKeyMaterial(eddsa.getPublicKey(), eddsa.getPublicKeyFile(), "app.jwt.eddsa.public-key-file");

        EdECPrivateKey activePrivate;
        EdECPublicKey activePublic;
        if (privPem == null && pubPem == null) {
            if (!eddsa.isAutoGenerate()) {
                throw new IllegalStateException(
                        "EdDSA mode requires app.jwt.eddsa.private-key(-file) and public-key(-file) "
                                + "(set app.jwt.eddsa.auto-generate=true only for local dev)"
                );
            }
            KeyPair generated = EdDsaKeyCodec.generateKeyPair();
            activePrivate = (EdECPrivateKey) generated.getPrivate();
            activePublic = (EdECPublicKey) generated.getPublic();
            log.warn("Generated ephemeral Ed25519 keypair for kid='{}' (dev mode only; do not use in production)", activeKeyId);
        } else {
            if (privPem == null || pubPem == null) {
                throw new IllegalStateException(
                        "EdDSA mode requires BOTH private key and public key to be configured for active kid '" + activeKeyId + "'"
                );
            }
            activePrivate = EdDsaKeyCodec.decodePrivateKey(privPem, "app.jwt.eddsa.private-key");
            activePublic = EdDsaKeyCodec.decodePublicKey(pubPem, "app.jwt.eddsa.public-key");
        }

        Map<String, Key> verificationKeys = new LinkedHashMap<>();
        List<Map<String, Object>> publicJwks = new ArrayList<>();

        putPublicKey(verificationKeys, publicJwks, activeKeyId, activePublic);
        loadPreviousPublicKeysFromCsv(eddsa.getPreviousPublicKeys(), verificationKeys, publicJwks);
        if (eddsa.getPreviousPublicKeyMap() != null) {
            for (Map.Entry<String, String> entry : eddsa.getPreviousPublicKeyMap().entrySet()) {
                String kid = requireNonBlank(entry.getKey(), "app.jwt.eddsa.previous-public-key-map contains a blank key id");
                putPublicKey(verificationKeys, publicJwks, kid,
                        EdDsaKeyCodec.decodePublicKey(entry.getValue(), "app.jwt.eddsa.previous-public-key-map." + kid));
            }
        }
        loadPreviousPublicKeysFromDirectory(eddsa.getPreviousPublicKeysDir(), verificationKeys, publicJwks);

        Map<String, Key> immutableKeys = Collections.unmodifiableMap(verificationKeys);
        JwtParser parser = Jwts.parser()
                .keyLocator(header -> locateVerificationKey(header, ALG_EDDSA, immutableKeys))
                .build();

        return new KeyRing(ALG_EDDSA, activeKeyId, activePrivate, immutableKeys, Collections.unmodifiableList(publicJwks), parser);
    }

    private KeyRing buildHs256KeyRing(JwtProperties props, String activeKeyId) {
        Map<String, Key> resolved = new LinkedHashMap<>();

        String activeSecret = props.getSecret();
        if (activeSecret != null && !activeSecret.isEmpty()) {
            putSecretKey(resolved, activeKeyId, toSecretKey(activeSecret, "app.jwt.secret"));
        }

        if (props.getKeys() != null) {
            for (Map.Entry<String, String> entry : props.getKeys().entrySet()) {
                String kid = requireNonBlank(entry.getKey(), "app.jwt.keys contains a blank key id");
                putSecretKey(resolved, kid, toSecretKey(entry.getValue(), "app.jwt.keys." + kid));
            }
        }

        String previousKeys = props.getPreviousKeys();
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
                putSecretKey(resolved, kid, toSecretKey(secret, "app.jwt.previous-keys[" + kid + "]"));
            }
        }

        Key activeSigningKey = resolved.get(activeKeyId);
        if (activeSigningKey == null) {
            throw new IllegalStateException(
                    "No JWT signing secret configured for active key id '" + activeKeyId
                            + "'; set app.jwt.secret or app.jwt.keys." + activeKeyId
            );
        }

        Map<String, Key> immutableKeys = Collections.unmodifiableMap(resolved);
        JwtParser parser = Jwts.parser()
                .keyLocator(header -> locateVerificationKey(header, ALG_HS256, immutableKeys))
                .build();

        return new KeyRing(ALG_HS256, activeKeyId, activeSigningKey, immutableKeys, List.of(), parser);
    }

    private static void loadPreviousPublicKeysFromCsv(
            String csv,
            Map<String, Key> verificationKeys,
            List<Map<String, Object>> publicJwks
    ) {
        if (csv == null || csv.isBlank()) {
            return;
        }
        for (String rawEntry : csv.split(",")) {
            String entry = rawEntry.trim();
            if (entry.isEmpty()) {
                continue;
            }
            int separator = entry.indexOf(':');
            if (separator <= 0 || separator == entry.length() - 1) {
                throw new IllegalStateException("app.jwt.eddsa.previous-public-keys entries must use 'kid:key' format");
            }
            String kid = requireNonBlank(entry.substring(0, separator), "app.jwt.eddsa.previous-public-keys contains a blank key id");
            String keyMaterial = entry.substring(separator + 1).trim();
            putPublicKey(verificationKeys, publicJwks, kid,
                    EdDsaKeyCodec.decodePublicKey(keyMaterial, "app.jwt.eddsa.previous-public-keys[" + kid + "]"));
        }
    }

    private static void loadPreviousPublicKeysFromDirectory(
            String dirPath,
            Map<String, Key> verificationKeys,
            List<Map<String, Object>> publicJwks
    ) {
        if (dirPath == null || dirPath.isBlank()) {
            return;
        }
        Path dir = Path.of(dirPath.trim());
        if (!Files.exists(dir)) {
            log.debug("Previous EdDSA public keys directory does not exist: {}", dir);
            return;
        }
        if (!Files.isDirectory(dir)) {
            throw new IllegalStateException("app.jwt.eddsa.previous-public-keys-dir is not a directory: " + dir);
        }
        try (Stream<Path> paths = Files.list(dir)) {
            List<Path> sorted = paths
                    .filter(Files::isRegularFile)
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        return name.endsWith(".pub.pem") || name.endsWith(".pub");
                    })
                    .sorted()
                    .toList();
            for (Path file : sorted) {
                String name = file.getFileName().toString();
                String kid = name.endsWith(".pub.pem")
                        ? name.substring(0, name.length() - ".pub.pem".length())
                        : name.substring(0, name.length() - ".pub".length());
                kid = requireNonBlank(kid, "Derived blank kid from file: " + name);
                String content = Files.readString(file, StandardCharsets.UTF_8);
                EdECPublicKey pubKey = EdDsaKeyCodec.decodePublicKey(content, file.toString());
                putPublicKey(verificationKeys, publicJwks, kid, pubKey);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read previous EdDSA public keys directory: " + dir, ex);
        }
    }

    private static void putPublicKey(
            Map<String, Key> target,
            List<Map<String, Object>> publicJwks,
            String kid,
            EdECPublicKey candidate
    ) {
        Key existing = target.get(kid);
        if (existing != null) {
            if (!MessageDigest.isEqual(existing.getEncoded(), candidate.getEncoded())) {
                throw new IllegalStateException("Conflicting EdDSA public keys configured for key id '" + kid + "'");
            }
            return;
        }
        target.put(kid, candidate);
        publicJwks.add(EdDsaKeyCodec.toPublicJwk(kid, candidate));
    }

    private static void putSecretKey(Map<String, Key> target, String kid, SecretKey candidate) {
        Key existing = target.get(kid);
        if (existing != null && !MessageDigest.isEqual(existing.getEncoded(), candidate.getEncoded())) {
            throw new IllegalStateException("Conflicting JWT secrets configured for key id '" + kid + "'");
        }
        target.putIfAbsent(kid, candidate);
    }

    private static String resolveKeyMaterial(String inline, String filePath, String filePropertyName) {
        if (inline != null && !inline.isBlank()) {
            return inline.trim();
        }
        if (filePath != null && !filePath.isBlank()) {
            Path path = Path.of(filePath.trim());
            try {
                return Files.readString(path, StandardCharsets.UTF_8).trim();
            } catch (IOException ex) {
                throw new IllegalStateException("Failed to read key file configured by " + filePropertyName + ": " + path, ex);
            }
        }
        return null;
    }

    private static Key locateVerificationKey(Header header, String expectedAlg, Map<String, Key> keys) {
        if (!(header instanceof JwsHeader jwsHeader)) {
            throw new UnsupportedJwtException("Expected signed JWS header");
        }
        String alg = jwsHeader.getAlgorithm();
        if (!expectedAlg.equals(alg)) {
            throw new UnsupportedJwtException("Unexpected JWT alg '" + alg + "'; expected '" + expectedAlg + "'");
        }
        String kid = jwsHeader.getKeyId();
        if (kid == null || kid.isBlank()) {
            throw MissingKeyIdException.INSTANCE;
        }
        Key key = keys.get(kid);
        if (key == null) {
            throw new UnsupportedJwtException("Unknown JWT key id: " + kid);
        }
        return key;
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

    private static String extractSubjectIfNotExpired(Claims claims) {
        Date expiration = claims.getExpiration();
        if (expiration != null && expiration.before(new Date())) {
            return null;
        }
        return claims.getSubject();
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

    private record KeyRing(
            String algorithm,
            String activeKeyId,
            Key signingKey,
            Map<String, Key> verificationKeys,
            List<Map<String, Object>> publicJwks,
            JwtParser kidJwtParser
    ) {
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
