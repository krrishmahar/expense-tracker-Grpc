package com.krrish.expensetracker.profile_service.dto;

import java.time.Instant;

/**
 * HTTP representation of a user profile.
 */
public record ProfileHttpResponse(
        String profileId,
        String fullName,
        String email,
        String profileImageUrl,
        Instant createdAt,
        Instant deletedAt,
        boolean isActive
) {
}
