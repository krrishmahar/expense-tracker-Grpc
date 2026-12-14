package com.krrish.expensetracker.profile_service.exception;

/**
 * Thrown when attempting to register with an email address that already exists.
 */
public class ProfileAlreadyExistsException extends RuntimeException {
    public ProfileAlreadyExistsException(String email) {
        super("Profile already exists for email: " + email);
    }
}
