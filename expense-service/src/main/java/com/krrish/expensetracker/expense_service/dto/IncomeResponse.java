package com.krrish.expensetracker.expense_service.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record IncomeResponse(
        String ownerEmail,
        BigDecimal amount,
        Instant updatedAt
) {}
