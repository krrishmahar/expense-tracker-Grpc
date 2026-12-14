package com.krrish.expensetracker.profile_service.dto;

import java.time.Instant;

/**
 * HTTP representation of JWT token metadata.
 */
public record TokenHttpResponse(String token, Instant issuedAt, Instant expiredAt) {
}
