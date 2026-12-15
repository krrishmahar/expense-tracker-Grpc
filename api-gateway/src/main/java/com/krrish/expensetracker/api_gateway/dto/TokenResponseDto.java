package com.krrish.expensetracker.api_gateway.dto;

import java.time.Instant;

public record TokenResponseDto(String token, Instant issuedAt, Instant expiredAt) {}
