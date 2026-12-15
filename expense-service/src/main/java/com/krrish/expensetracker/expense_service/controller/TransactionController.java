package com.krrish.expensetracker.expense_service.controller;

import com.krrish.expensetracker.expense_service.dto.CreateTransactionRequest;
import com.krrish.expensetracker.expense_service.dto.TransactionResponse;
import com.krrish.expensetracker.expense_service.dto.UpdateTransactionRequest;
import com.krrish.expensetracker.expense_service.enums.EntryType;
import com.krrish.expensetracker.expense_service.service.ExpenseMapper;
import com.krrish.expensetracker.expense_service.service.TransactionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * REST endpoints for managing user-scoped income and expense transactions.
 */
@RestController
@RequestMapping("/api/v1/transactions")
@RequiredArgsConstructor
@Tag(name = "Transactions", description = "CRUD and filtered listing for transactions")
public class TransactionController {

    private final TransactionService transactionService;
    private final ExpenseMapper mapper;

    @PostMapping
    @Operation(summary = "Create a transaction")
    public ResponseEntity<TransactionResponse> create(
            @Valid @RequestBody CreateTransactionRequest request,
            Authentication authentication
    ) {
        var created = transactionService.createTransaction(
                request.amount(),
                request.categoryId(),
                request.type(),
                request.description(),
                request.occurredAt(),
                authentication.getName()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toHttp(created));
    }

    @GetMapping
    @Operation(summary = "List transactions with optional categoryId and type filters")
    public ResponseEntity<List<TransactionResponse>> list(
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) EntryType type,
            Authentication authentication
    ) {
        var transactions = transactionService.listTransactions(authentication.getName(), categoryId, type)
                .stream()
                .map(mapper::toHttp)
                .toList();
        return ResponseEntity.ok(transactions);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a transaction by ID")
    public ResponseEntity<TransactionResponse> get(@PathVariable UUID id, Authentication authentication) {
        var transaction = transactionService.getTransaction(id, authentication.getName());
        return ResponseEntity.ok(mapper.toHttp(transaction));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update a transaction")
    public ResponseEntity<TransactionResponse> update(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateTransactionRequest request,
            Authentication authentication
    ) {
        var updated = transactionService.updateTransaction(
                id,
                request.amount(),
                request.categoryId(),
                request.type(),
                request.description(),
                request.occurredAt(),
                authentication.getName()
        );
        return ResponseEntity.ok(mapper.toHttp(updated));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete a transaction")
    public ResponseEntity<Void> delete(@PathVariable UUID id, Authentication authentication) {
        transactionService.deleteTransaction(id, authentication.getName());
        return ResponseEntity.noContent().build();
    }
}
