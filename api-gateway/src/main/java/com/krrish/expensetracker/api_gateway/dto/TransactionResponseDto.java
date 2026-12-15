package com.krrish.expensetracker.api_gateway.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record TransactionResponseDto(
        String id,
        BigDecimal amount,
        String categoryId,
        GatewayEntryType type,
        String description,
        Instant occurredAt
) {}
