package com.krrish.expensetracker.expense_service.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ValidationUtilsTest {

    @Test
    void normalizeOwnerEmailTrimsAndLowercases() {
        assertThat(ValidationUtils.normalizeOwnerEmail("  User@Example.COM "))
                .isEqualTo("user@example.com");
        assertThatThrownBy(() -> ValidationUtils.normalizeOwnerEmail("  "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void parseUuidValidatesFormat() {
        UUID id = UUID.randomUUID();
        assertThat(ValidationUtils.parseUuid(" " + id + " ", "id")).isEqualTo(id);
        assertThatThrownBy(() -> ValidationUtils.parseUuid("not-a-uuid", "id"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void parseDecimalAmountEnforcesScaleDigitsAndSign() {
        assertThat(ValidationUtils.parseDecimalAmount("999999999999.1234", "amount", false))
                .isEqualByComparingTo("999999999999.1234");
        assertThat(ValidationUtils.parseDecimalAmount("0.00", "amount", true))
                .isEqualByComparingTo(BigDecimal.ZERO);

        assertThatThrownBy(() -> ValidationUtils.parseDecimalAmount("0", "amount", false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ValidationUtils.parseDecimalAmount("-5.00", "amount", true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ValidationUtils.parseDecimalAmount("10.12345", "amount", false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ValidationUtils.parseDecimalAmount("1234567890123456.00", "amount", false))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
