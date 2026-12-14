package com.krrish.expensetracker.profile_service.dto;

/**
 * HTTP response returned on user registration.
 */
public record AuthHttpResponse(TokenHttpResponse token, ProfileHttpResponse profile) {
}
