package com.krrish.expensetracker.expense_service.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.EdECPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * Ed25519 (EdDSA) public-key decoding helper for JWKS and static key verification.
 */
public final class EdDsaKeyCodec {

    private static final String ALGORITHM = "Ed25519";
    private static final int RAW_PUBLIC_KEY_BYTES = 32;
    // RFC 8410 ASN.1 SubjectPublicKeyInfo prefix for Ed25519 (OID 1.3.101.112)
    private static final byte[] ED25519_SPKI_PREFIX = new byte[]{
            0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00
    };

    private EdDsaKeyCodec() {
    }

    public static EdECPublicKey decodePublicKey(String pemOrBase64OrRawX, String source) {
        if (pemOrBase64OrRawX == null || pemOrBase64OrRawX.isBlank()) {
            throw new IllegalStateException(source + " must not be blank");
        }
        try {
            String trimmed = pemOrBase64OrRawX.trim();
            byte[] spki;
            if (trimmed.contains("BEGIN PUBLIC KEY")) {
                String normalized = trimmed
                        .replace("-----BEGIN PUBLIC KEY-----", "")
                        .replace("-----END PUBLIC KEY-----", "")
                        .replace("\\n", "")
                        .replaceAll("\\s+", "");
                spki = decodeBase64Flexible(normalized);
            } else {
                byte[] decoded = decodeBase64Flexible(trimmed);
                spki = decoded.length == RAW_PUBLIC_KEY_BYTES ? prependSpkiPrefix(decoded) : decoded;
            }
            return (EdECPublicKey) KeyFactory.getInstance(ALGORITHM).generatePublic(new X509EncodedKeySpec(spki));
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalStateException("Failed to decode Ed25519 public key from " + source, ex);
        }
    }

    public static EdECPublicKey decodeRawX(String base64UrlX) {
        if (base64UrlX == null || base64UrlX.isBlank()) {
            throw new IllegalArgumentException("JWK 'x' coordinate must not be blank");
        }
        byte[] rawX = Base64.getUrlDecoder().decode(base64UrlX.trim());
        if (rawX.length != RAW_PUBLIC_KEY_BYTES) {
            throw new IllegalArgumentException("Ed25519 JWK 'x' must be 32 bytes, got " + rawX.length);
        }
        try {
            return (EdECPublicKey) KeyFactory.getInstance(ALGORITHM)
                    .generatePublic(new X509EncodedKeySpec(prependSpkiPrefix(rawX)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Ed25519 KeyFactory unavailable on this JVM", ex);
        }
    }

    private static byte[] prependSpkiPrefix(byte[] rawX) {
        byte[] spki = new byte[ED25519_SPKI_PREFIX.length + rawX.length];
        System.arraycopy(ED25519_SPKI_PREFIX, 0, spki, 0, ED25519_SPKI_PREFIX.length);
        System.arraycopy(rawX, 0, spki, ED25519_SPKI_PREFIX.length, rawX.length);
        return spki;
    }

    private static byte[] decodeBase64Flexible(String value) {
        String clean = new String(value.replaceAll("\\s+", "").getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
        if (clean.indexOf('-') >= 0 || clean.indexOf('_') >= 0) {
            return Base64.getUrlDecoder().decode(clean);
        }
        try {
            return Base64.getDecoder().decode(clean);
        } catch (IllegalArgumentException ex) {
            return Base64.getUrlDecoder().decode(clean);
        }
    }
}
