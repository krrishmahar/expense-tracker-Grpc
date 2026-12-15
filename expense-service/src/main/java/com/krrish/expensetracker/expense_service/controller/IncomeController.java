package com.krrish.expensetracker.expense_service.controller;

import com.krrish.expensetracker.expense_service.dto.AddIncomeRequest;
import com.krrish.expensetracker.expense_service.dto.IncomeResponse;
import com.krrish.expensetracker.expense_service.dto.SetIncomeRequest;
import com.krrish.expensetracker.expense_service.service.ExpenseMapper;
import com.krrish.expensetracker.expense_service.service.IncomeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for reading, replacing, and adding to the authenticated user's base income.
 */
@RestController
@RequestMapping("/api/v1/income")
@RequiredArgsConstructor
@Tag(name = "Income", description = "Manage user base income")
public class IncomeController {

    private final IncomeService incomeService;
    private final ExpenseMapper mapper;

    @GetMapping
    @Operation(summary = "Get current base income")
    public ResponseEntity<IncomeResponse> get(Authentication authentication) {
        var income = incomeService.getIncome(authentication.getName());
        return ResponseEntity.ok(mapper.toHttp(income));
    }

    @PutMapping
    @Operation(summary = "Set (replace) base income")
    public ResponseEntity<IncomeResponse> set(
            @Valid @RequestBody SetIncomeRequest request,
            Authentication authentication
    ) {
        var income = incomeService.setIncome(authentication.getName(), request.amount());
        return ResponseEntity.ok(mapper.toHttp(income));
    }

    @PostMapping("/add")
    @Operation(summary = "Increment base income")
    public ResponseEntity<IncomeResponse> add(
            @Valid @RequestBody AddIncomeRequest request,
            Authentication authentication
    ) {
        var income = incomeService.addIncome(authentication.getName(), request.amount());
        return ResponseEntity.ok(mapper.toHttp(income));
    }
}
