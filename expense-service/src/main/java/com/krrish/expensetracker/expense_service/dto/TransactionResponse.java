package com.krrish.expensetracker.expense_service.dto;

import com.krrish.expensetracker.expense_service.enums.EntryType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record TransactionResponse(
        UUID id,
        BigDecimal amount,
        UUID categoryId,
        String categoryName,
        EntryType type,
        String description,
        Instant occurredAt
) {}
