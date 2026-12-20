package com.krrish.expensetracker.profile_service.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Configuration properties for JWT token issuance, validation, and key rotation.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.jwt")
public class JwtProperties {
    /**
     * Key ID ({@code kid}) assigned to newly signed tokens and mapped to the active signing key.
     */
    private String activeKeyId = "v1";

    /**
     * Active HMAC secret (>= 32 UTF-8 bytes) mapped to {@link #activeKeyId}.
     */
    private String secret;

    /**
     * Structured map of {@code kid -> secret} used for signing (by {@link #activeKeyId}) and verification.
     */
    private Map<String, String> keys = new LinkedHashMap<>();

    /**
     * Comma-separated {@code kid:secret} pairs for previous verification keys during rotation.
     */
    private String previousKeys;

    private long expirationMs = 86_400_000L;
}
