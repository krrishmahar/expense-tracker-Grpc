package com.krrish.expensetracker.api_gateway.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record IncomeResponseDto(String ownerEmail, BigDecimal amount, Instant updatedAt) {}
