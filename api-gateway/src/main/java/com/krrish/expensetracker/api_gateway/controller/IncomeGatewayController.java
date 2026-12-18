package com.krrish.expensetracker.api_gateway.controller;

import com.krrish.expensetracker.api_gateway.dto.AddIncomeRequestDto;
import com.krrish.expensetracker.api_gateway.dto.IncomeResponseDto;
import com.krrish.expensetracker.api_gateway.dto.SetIncomeRequestDto;
import com.krrish.expensetracker.api_gateway.grpc.GrpcStubResolver;
import com.krrish.expensetracker.api_gateway.service.GatewayMapper;
import com.krrish.expensetracker.expense.crud.AddIncomeRequest;
import com.krrish.expensetracker.expense.crud.GetIncomeRequest;
import com.krrish.expensetracker.expense.crud.SetIncomeRequest;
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
import reactor.core.publisher.Mono;

/**
 * Reactive REST-to-gRPC facade for base income management.
 */
@RestController
@RequestMapping("/api/v1/income")
@RequiredArgsConstructor
@Tag(name = "Income", description = "Gateway endpoints backed by ExpenseService gRPC")
public class IncomeGatewayController {

    private final GrpcStubResolver grpc;
    private final GatewayMapper mapper;

    @GetMapping
    @Operation(summary = "Get current base income")
    public Mono<ResponseEntity<IncomeResponseDto>> get(Authentication authentication) {
        return mapper.callExpenseGrpc(() -> {
            var grpcResp = grpc.expenseStub().getIncome(GetIncomeRequest.newBuilder()
                    .setOwnerEmail(authentication.getName())
                    .build());
            return ResponseEntity.ok(mapper.toIncomeResponse(grpcResp.getIncome()));
        }, true);
    }

    @PutMapping
    @Operation(summary = "Set (replace) base income")
    public Mono<ResponseEntity<IncomeResponseDto>> set(
            @Valid @RequestBody SetIncomeRequestDto request,
            Authentication authentication
    ) {
        return mapper.callExpenseGrpc(() -> {
            var grpcResp = grpc.expenseStub().setIncome(SetIncomeRequest.newBuilder()
                    .setOwnerEmail(authentication.getName())
                    .setAmount(request.amount().toPlainString())
                    .build());
            return ResponseEntity.ok(mapper.toIncomeResponse(grpcResp.getIncome()));
        }, false);
    }

    @PostMapping("/add")
    @Operation(summary = "Increment base income")
    public Mono<ResponseEntity<IncomeResponseDto>> add(
            @Valid @RequestBody AddIncomeRequestDto request,
            Authentication authentication
    ) {
        return mapper.callExpenseGrpc(() -> {
            var grpcResp = grpc.expenseStub().addIncome(AddIncomeRequest.newBuilder()
                    .setOwnerEmail(authentication.getName())
                    .setAmount(request.amount().toPlainString())
                    .build());
            return ResponseEntity.ok(mapper.toIncomeResponse(grpcResp.getIncome()));
        }, false);
    }
}
