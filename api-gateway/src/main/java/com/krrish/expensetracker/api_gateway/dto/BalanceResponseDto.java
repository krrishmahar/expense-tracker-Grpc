package com.krrish.expensetracker.api_gateway.dto;

import java.math.BigDecimal;

public record BalanceResponseDto(BigDecimal totalIncome, BigDecimal totalExpense, BigDecimal netBalance) {}
