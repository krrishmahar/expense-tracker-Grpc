package com.krrish.expensetracker.api_gateway.controller;

import com.krrish.expensetracker.api_gateway.dto.GatewayEntryType;
import com.krrish.expensetracker.api_gateway.dto.TransactionRequestDto;
import com.krrish.expensetracker.api_gateway.dto.TransactionResponseDto;
import com.krrish.expensetracker.api_gateway.grpc.GrpcStubResolver;
import com.krrish.expensetracker.api_gateway.service.GatewayMapper;
import com.krrish.expensetracker.expense.crud.CreateTransactionRequest;
import com.krrish.expensetracker.expense.crud.DeleteTransactionRequest;
import com.krrish.expensetracker.expense.crud.GetTransactionRequest;
import com.krrish.expensetracker.expense.crud.ListTransactionsRequest;
import com.krrish.expensetracker.expense.crud.UpdateTransactionRequest;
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
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * Reactive REST-to-gRPC facade for user-scoped transaction CRUD and filtering.
 */
@RestController
@RequestMapping("/api/v1/transactions")
@RequiredArgsConstructor
@Tag(name = "Transactions", description = "Gateway endpoints backed by ExpenseService gRPC")
public class TransactionGatewayController {

    private final GrpcStubResolver grpc;
    private final GatewayMapper mapper;

    @PostMapping
    @Operation(summary = "Create a transaction")
    public Mono<ResponseEntity<TransactionResponseDto>> create(
            @Valid @RequestBody TransactionRequestDto request,
            Authentication authentication
    ) {
        return mapper.callExpenseGrpc(() -> {
            var grpcResp = grpc.expenseStub().createTransaction(CreateTransactionRequest.newBuilder()
                    .setTransaction(mapper.toProtoTransaction(null, request, authentication.getName()))
                    .build());
            return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toTransactionResponse(grpcResp.getTransaction()));
        }, false);
    }

    @GetMapping
    @Operation(summary = "List transactions with optional categoryId and type filters")
    public Mono<ResponseEntity<List<TransactionResponseDto>>> list(
            @RequestParam(required = false) String categoryId,
            @RequestParam(required = false) GatewayEntryType type,
            Authentication authentication
    ) {
        return mapper.callExpenseGrpc(() -> {
            ListTransactionsRequest.Builder req = ListTransactionsRequest.newBuilder()
                    .setOwnerEmail(authentication.getName())
                    .setType(mapper.toProtoEntryType(type));
            if (categoryId != null && !categoryId.isBlank()) {
                req.setCategoryId(categoryId.trim());
            }
            var grpcResp = grpc.expenseStub().listTransactions(req.build());
            var list = grpcResp.getTransactionsList().stream()
                    .map(mapper::toTransactionResponse)
                    .toList();
            return ResponseEntity.ok(list);
        }, true);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a transaction by ID")
    public Mono<ResponseEntity<TransactionResponseDto>> get(@PathVariable String id, Authentication authentication) {
        return mapper.callExpenseGrpc(() -> {
            var grpcResp = grpc.expenseStub().getTransaction(GetTransactionRequest.newBuilder()
                    .setTransactionId(id)
                    .setOwnerEmail(authentication.getName())
                    .build());
            return ResponseEntity.ok(mapper.toTransactionResponse(grpcResp.getTransaction()));
        }, true);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update a transaction")
    public Mono<ResponseEntity<TransactionResponseDto>> update(
            @PathVariable String id,
            @Valid @RequestBody TransactionRequestDto request,
            Authentication authentication
    ) {
        return mapper.callExpenseGrpc(() -> {
            var grpcResp = grpc.expenseStub().updateTransaction(UpdateTransactionRequest.newBuilder()
                    .setTransaction(mapper.toProtoTransaction(id, request, authentication.getName()))
                    .build());
            return ResponseEntity.ok(mapper.toTransactionResponse(grpcResp.getTransaction()));
        }, false);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete a transaction")
    public Mono<ResponseEntity<Void>> delete(@PathVariable String id, Authentication authentication) {
        return mapper.callExpenseGrpc(() -> {
            grpc.expenseStub().deleteTransaction(DeleteTransactionRequest.newBuilder()
                    .setTransactionId(id)
                    .setOwnerEmail(authentication.getName())
                    .build());
            return ResponseEntity.noContent().<Void>build();
        }, false);
    }
}
