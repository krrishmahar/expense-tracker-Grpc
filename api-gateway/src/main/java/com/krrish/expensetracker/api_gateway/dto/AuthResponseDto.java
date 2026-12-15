package com.krrish.expensetracker.api_gateway.dto;

public record AuthResponseDto(TokenResponseDto token, ProfileResponseDto profile) {}
