package com.krrish.expensetracker.expense_service.controller;

import com.krrish.expensetracker.expense_service.dto.BalanceResponse;
import com.krrish.expensetracker.expense_service.service.BalanceService;
import com.krrish.expensetracker.expense_service.service.ExpenseMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint for retrieving the authenticated user's net balance summary.
 */
@RestController
@RequestMapping("/api/v1/balance")
@RequiredArgsConstructor
@Tag(name = "Balance", description = "Computed total income, expense, and net balance")
public class BalanceController {

    private final BalanceService balanceService;
    private final ExpenseMapper mapper;

    @GetMapping
    @Operation(summary = "Get total income, total expense, and net balance")
    public ResponseEntity<BalanceResponse> get(Authentication authentication) {
        var balance = balanceService.getBalance(authentication.getName());
        return ResponseEntity.ok(mapper.toHttp(balance));
    }
}
