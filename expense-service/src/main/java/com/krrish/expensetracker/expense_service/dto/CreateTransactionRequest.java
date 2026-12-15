package com.krrish.expensetracker.expense_service.dto;

import com.krrish.expensetracker.expense_service.enums.EntryType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CreateTransactionRequest(
        @NotNull(message = "amount is required")
        @DecimalMin(value = "0.0001", message = "amount must be greater than zero")
        @Digits(integer = 15, fraction = 4, message = "amount supports up to 15 integer and 4 decimal digits")
        BigDecimal amount,

        @NotNull(message = "categoryId is required")
        UUID categoryId,

        @NotNull(message = "type is required")
        EntryType type,

        @Size(max = 500, message = "description cannot exceed 500 characters")
        String description,

        Instant occurredAt
) {}
