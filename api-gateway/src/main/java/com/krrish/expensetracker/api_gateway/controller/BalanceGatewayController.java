package com.krrish.expensetracker.api_gateway.controller;

import com.krrish.expensetracker.api_gateway.dto.BalanceResponseDto;
import com.krrish.expensetracker.api_gateway.grpc.GrpcStubResolver;
import com.krrish.expensetracker.api_gateway.service.GatewayMapper;
import com.krrish.expensetracker.expense.crud.GetBalanceRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/**
 * Reactive REST-to-gRPC facade for computed user balance summary.
 */
@RestController
@RequestMapping("/api/v1/balance")
@RequiredArgsConstructor
@Tag(name = "Balance", description = "Gateway endpoint backed by ExpenseService gRPC")
public class BalanceGatewayController {

    private final GrpcStubResolver grpc;
    private final GatewayMapper mapper;

    @GetMapping
    @Operation(summary = "Get total income, total expense, and net balance")
    public Mono<ResponseEntity<BalanceResponseDto>> get(Authentication authentication) {
        return mapper.callExpenseGrpc(() -> {
            var grpcResp = grpc.expenseStub().getBalance(GetBalanceRequest.newBuilder()
                    .setOwnerEmail(authentication.getName())
                    .build());
            return ResponseEntity.ok(mapper.toBalanceResponse(grpcResp.getBalance()));
        }, true);
    }
}
