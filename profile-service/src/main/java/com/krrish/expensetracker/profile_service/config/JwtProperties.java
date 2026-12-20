package com.krrish.expensetracker.profile_service.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Configuration properties for JWT token issuance, validation, EdDSA/JWKS, and key rotation.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.jwt")
public class JwtProperties {
    /**
     * Signing algorithm: {@code EdDSA} (recommended asymmetric Ed25519 + JWKS) or {@code HS256} (legacy symmetric).
     */
    private String algorithm = "HS256";

    /**
     * Key ID ({@code kid}) assigned to newly signed tokens and mapped to the active signing key.
     */
    private String activeKeyId = "v1";

    /**
     * Active HMAC secret (>= 32 UTF-8 bytes) mapped to {@link #activeKeyId} when using HS256.
     */
    private String secret;

    /**
     * Structured map of {@code kid -> secret} used for HS256 signing and verification.
     */
    private Map<String, String> keys = new LinkedHashMap<>();

    /**
     * Comma-separated {@code kid:secret} pairs for previous HS256 verification keys during rotation.
     */
    private String previousKeys;

    /**
     * EdDSA (Ed25519) keypair and JWKS publication settings.
     */
    private EddsaProperties eddsa = new EddsaProperties();

    private long expirationMs = 86_400_000L;

    @Getter
    @Setter
    public static class EddsaProperties {
        /**
         * Active Ed25519 private key (PKCS#8 PEM or Base64). Prefer {@link #privateKeyFile} in production.
         */
        private String privateKey;

        /**
         * Active Ed25519 public key (X.509 SPKI PEM, Base64, or raw 32-byte Base64URL {@code x}).
         */
        private String publicKey;

        /**
         * Path to PKCS#8 Ed25519 private key file loaded on startup/restart.
         */
        private String privateKeyFile;

        /**
         * Path to X.509 Ed25519 public key file loaded on startup/restart.
         */
        private String publicKeyFile;

        /**
         * Comma-separated {@code kid:base64OrRawX} previous Ed25519 public keys published on JWKS during rotation.
         */
        private String previousPublicKeys;

        /**
         * Structured map of {@code kid -> publicKey} for previous Ed25519 public keys.
         */
        private Map<String, String> previousPublicKeyMap = new LinkedHashMap<>();

        /**
         * Optional directory of {@code <kid>.pub.pem} or {@code <kid>.pub} files loaded as previous public keys.
         */
        private String previousPublicKeysDir;

        /**
         * Generates an ephemeral Ed25519 keypair if no key is configured (local dev ONLY; must be false in prod).
         */
        private boolean autoGenerate = false;

        /**
         * {@code Cache-Control: public, max-age=<seconds>} header advertised on {@code /.well-known/jwks.json}.
         * Keep aligned with verifier cache TTL (Auth0 recommends 5-10 minutes).
         */
        private long jwksCacheMaxAgeSeconds = 300L;
    }
}
