package com.krrish.expensetracker.profile_service.exception;

/**
 * Thrown when a requested profile cannot be found.
 */
public class ProfileNotFoundException extends RuntimeException {
    public ProfileNotFoundException(String email) {
        super("Profile not found for email: " + email);
    }
}
