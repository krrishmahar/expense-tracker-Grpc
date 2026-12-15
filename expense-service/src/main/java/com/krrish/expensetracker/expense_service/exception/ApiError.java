package com.krrish.expensetracker.expense_service.exception;

import java.time.Instant;

public record ApiError(
        Instant timestamp,
        int status,
        String error,
        String message)
{}
