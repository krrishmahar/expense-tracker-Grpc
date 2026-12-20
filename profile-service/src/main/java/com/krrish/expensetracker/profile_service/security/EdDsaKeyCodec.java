package com.krrish.expensetracker.profile_service.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.EdECPrivateKey;
import java.security.interfaces.EdECPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Ed25519 (EdDSA) key encoding/decoding and RFC 8037 JWK serialization helpers.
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

    public static KeyPair generateKeyPair() {
        try {
            return KeyPairGenerator.getInstance(ALGORITHM).generateKeyPair();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Ed25519 KeyPairGenerator unavailable on this JVM", ex);
        }
    }

    public static EdECPrivateKey decodePrivateKey(String pemOrBase64, String propertyName) {
        if (pemOrBase64 == null || pemOrBase64.isBlank()) {
            throw new IllegalStateException(propertyName + " must not be blank");
        }
        try {
            byte[] der = decodePemOrBase64(pemOrBase64);
            var key = KeyFactory.getInstance(ALGORITHM).generatePrivate(new PKCS8EncodedKeySpec(der));
            return (EdECPrivateKey) key;
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalStateException("Failed to decode Ed25519 private key from " + propertyName, ex);
        }
    }

    public static EdECPublicKey decodePublicKey(String pemOrBase64OrRawX, String propertyName) {
        if (pemOrBase64OrRawX == null || pemOrBase64OrRawX.isBlank()) {
            throw new IllegalStateException(propertyName + " must not be blank");
        }
        try {
            String trimmed = pemOrBase64OrRawX.trim();
            byte[] spki;
            if (trimmed.contains("BEGIN PUBLIC KEY")) {
                spki = decodePemOrBase64(trimmed);
            } else {
                byte[] decoded = decodeBase64Flexible(trimmed);
                if (decoded.length == RAW_PUBLIC_KEY_BYTES) {
                    spki = prependSpkiPrefix(decoded);
                } else {
                    spki = decoded;
                }
            }
            var key = KeyFactory.getInstance(ALGORITHM).generatePublic(new X509EncodedKeySpec(spki));
            return (EdECPublicKey) key;
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalStateException("Failed to decode Ed25519 public key from " + propertyName, ex);
        }
    }

    public static Map<String, Object> toPublicJwk(String kid, EdECPublicKey publicKey) {
        byte[] encoded = publicKey.getEncoded();
        if (encoded == null || encoded.length != ED25519_SPKI_PREFIX.length + RAW_PUBLIC_KEY_BYTES) {
            throw new IllegalStateException("Unexpected Ed25519 X.509 public key encoding length");
        }
        byte[] rawX = Arrays.copyOfRange(encoded, ED25519_SPKI_PREFIX.length, encoded.length);
        Map<String, Object> jwk = new LinkedHashMap<>();
        jwk.put("kty", "OKP");
        jwk.put("crv", "Ed25519");
        jwk.put("kid", kid);
        jwk.put("use", "sig");
        jwk.put("alg", "EdDSA");
        jwk.put("x", Base64.getUrlEncoder().withoutPadding().encodeToString(rawX));
        return jwk;
    }

    private static byte[] prependSpkiPrefix(byte[] rawX) {
        byte[] spki = new byte[ED25519_SPKI_PREFIX.length + rawX.length];
        System.arraycopy(ED25519_SPKI_PREFIX, 0, spki, 0, ED25519_SPKI_PREFIX.length);
        System.arraycopy(rawX, 0, spki, ED25519_SPKI_PREFIX.length, rawX.length);
        return spki;
    }

    private static byte[] decodePemOrBase64(String input) {
        String normalized = input
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replace("\\n", "")
                .replaceAll("\\s+", "");
        return decodeBase64Flexible(normalized);
    }

    private static byte[] decodeBase64Flexible(String value) {
        byte[] raw = value.replaceAll("\\s+", "").getBytes(StandardCharsets.UTF_8);
        String clean = new String(raw, StandardCharsets.UTF_8);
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
