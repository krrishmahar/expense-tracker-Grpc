package com.krrish.expensetracker.api_gateway.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CategoryRequestDto(
        @NotBlank(message = "name is required") @Size(max = 100, message = "name cannot exceed 100 characters") String name,
        @NotNull(message = "type is required") GatewayEntryType type
) {}
