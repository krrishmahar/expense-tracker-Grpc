package com.krrish.expensetracker.expense_service.service;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.UUID;

/**
 * Shared input normalization and numeric/UUID parsing helpers across expense-service.
 */
public final class ValidationUtils {

    private static final int MAX_SCALE = 4;
    private static final int MAX_INTEGER_DIGITS = 15;

    private ValidationUtils() {
    }

    public static String normalizeOwnerEmail(String ownerEmail) {
        if (ownerEmail == null || ownerEmail.isBlank()) {
            throw new IllegalArgumentException("ownerEmail must not be blank");
        }
        return ownerEmail.trim().toLowerCase(Locale.ROOT);
    }

    public static UUID parseUuid(String raw, String fieldName) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(fieldName + " must be a valid UUID");
        }
    }

    public static BigDecimal parseDecimalAmount(String raw, String fieldName, boolean allowZero) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
        BigDecimal parsed;
        try {
            parsed = new BigDecimal(raw.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(fieldName + " must be a valid decimal number");
        }
        return validateDecimalAmount(parsed, fieldName, allowZero);
    }

    public static BigDecimal validateDecimalAmount(BigDecimal amount, String fieldName, boolean allowZero) {
        if (amount == null) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
        if (allowZero ? amount.compareTo(BigDecimal.ZERO) < 0 : amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(
                    fieldName + (allowZero ? " must be zero or positive" : " must be greater than zero")
            );
        }
        BigDecimal normalized = amount.stripTrailingZeros();
        int scale = Math.max(0, normalized.scale());
        int integerDigits = normalized.precision() - normalized.scale();
        if (scale > MAX_SCALE) {
            throw new IllegalArgumentException(fieldName + " supports at most " + MAX_SCALE + " decimal places");
        }
        if (integerDigits > MAX_INTEGER_DIGITS) {
            throw new IllegalArgumentException(fieldName + " exceeds maximum allowed digits");
        }
        return amount;
    }
}
