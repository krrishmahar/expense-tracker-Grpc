package com.krrish.expensetracker.api_gateway.dto;

import java.time.Instant;

public record ProfileResponseDto(
        String profileId,
        String fullName,
        String email,
        String profileImageUrl,
        Instant createdAt,
        Instant deletedAt,
        boolean isActive
) {}
