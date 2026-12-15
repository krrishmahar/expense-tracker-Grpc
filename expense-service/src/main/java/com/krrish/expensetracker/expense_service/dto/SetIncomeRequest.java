package com.krrish.expensetracker.expense_service.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record SetIncomeRequest(
        @NotNull(message = "amount is required")
        @DecimalMin(value = "0.0000", message = "amount must be zero or positive")
        @Digits(integer = 15, fraction = 4, message = "amount supports up to 15 integer and 4 decimal digits")
        BigDecimal amount
) {}
