package com.krrish.expensetracker.expense_service.dto;

import com.krrish.expensetracker.expense_service.enums.EntryType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateCategoryRequest(
        @NotBlank(message = "Category name is required")
        @Size(max = 100, message = "Category name cannot exceed 100 characters")
        String name,

        @NotNull(message = "Category type is required")
        EntryType type
) {}
