package com.krrish.expensetracker.api_gateway.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;

public record TransactionRequestDto(
        @NotNull(message = "amount is required")
        @DecimalMin(value = "0.0001", message = "amount must be greater than zero")
        @Digits(integer = 15, fraction = 4, message = "amount supports up to 15 integer and 4 decimal digits")
        BigDecimal amount,

        @NotBlank(message = "categoryId is required")
        String categoryId,

        @NotNull(message = "type is required")
        GatewayEntryType type,

        @Size(max = 500, message = "description cannot exceed 500 characters")
        String description,

        Instant occurredAt
) {}
