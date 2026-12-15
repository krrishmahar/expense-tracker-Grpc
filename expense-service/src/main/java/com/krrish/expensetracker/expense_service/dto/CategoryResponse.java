package com.krrish.expensetracker.expense_service.dto;

import com.krrish.expensetracker.expense_service.enums.EntryType;

import java.util.UUID;

public record CategoryResponse(
        UUID id,
        String name,
        EntryType type
) {}
