package com.krrish.expensetracker.profile_service.exception;

/**
 * Thrown when login credentials are invalid or the account is inactive.
 */
public class InvalidCredentialsException extends RuntimeException {
    public InvalidCredentialsException(String message) {
        super(message);
    }
}
