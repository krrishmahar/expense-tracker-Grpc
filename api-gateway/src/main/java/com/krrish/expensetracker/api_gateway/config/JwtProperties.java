package com.krrish.expensetracker.api_gateway.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JWT verification and key-rotation settings shared with profile-service and expense-service.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.jwt")
public class JwtProperties {
    /**
     * Key ID ({@code kid}) identifying the active signing key.
     */
    private String activeKeyId = "v1";

    /**
     * Active HMAC secret (>= 32 UTF-8 bytes) mapped to {@link #activeKeyId}.
     */
    private String secret;

    /**
     * Structured map of {@code kid -> secret} used for verification during rotation windows.
     */
    private Map<String, String> keys = new LinkedHashMap<>();

    /**
     * Comma-separated {@code kid:secret} pairs for previous verification keys during rotation.
     */
    private String previousKeys;
}
