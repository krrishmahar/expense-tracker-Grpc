package com.krrish.expensetracker.profile_service.controller;

import com.krrish.expensetracker.profile_service.security.JwtService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Publishes the JSON Web Key Set (public Ed25519 keys only) for JWT verification by other services.
 */
@RestController
@RequiredArgsConstructor
@Tag(name = "JWKS", description = "Public JSON Web Key Set endpoint for EdDSA JWT verification")
public class JwksController {

    private final JwtService jwtService;

    @GetMapping(value = "/.well-known/jwks.json", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Get active and overlap-window public signing keys (JWKS)")
    public ResponseEntity<Map<String, Object>> getJwks() {
        long maxAgeSeconds = jwtService.getJwksCacheMaxAgeSeconds();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(maxAgeSeconds, TimeUnit.SECONDS).cachePublic())
                .body(jwtService.getJwks());
    }
}
