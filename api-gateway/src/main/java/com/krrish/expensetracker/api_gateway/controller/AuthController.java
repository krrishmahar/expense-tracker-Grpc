package com.krrish.expensetracker.api_gateway.controller;

import com.krrish.expensetracker.api_gateway.dto.AuthResponseDto;
import com.krrish.expensetracker.api_gateway.dto.LoginRequestDto;
import com.krrish.expensetracker.api_gateway.dto.ProfileResponseDto;
import com.krrish.expensetracker.api_gateway.dto.RegisterRequestDto;
import com.krrish.expensetracker.api_gateway.dto.TokenResponseDto;
import com.krrish.expensetracker.api_gateway.grpc.GrpcStubResolver;
import com.krrish.expensetracker.api_gateway.service.GatewayMapper;
import com.krrish.expensetracker.profile.LoginRequest;
import com.krrish.expensetracker.profile.ProfileRequest;
import com.krrish.expensetracker.profile.RegisterRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/**
 * Reactive REST-to-gRPC facade for user registration, login, and profile retrieval.
 */
@RestController
@RequiredArgsConstructor
@Tag(name = "Authentication & Profile", description = "Gateway endpoints backed by ProfileService gRPC")
public class AuthController {

    private final GrpcStubResolver grpc;
    private final GatewayMapper mapper;

    @PostMapping("/api/v1/auth/register")
    @Operation(summary = "Register a new user account")
    public Mono<ResponseEntity<AuthResponseDto>> register(@Valid @RequestBody RegisterRequestDto request) {
        return mapper.callProfileGrpc(() -> {
            var grpcResp = grpc.profileStub().register(RegisterRequest.newBuilder()
                    .setFullName(request.fullName())
                    .setEmail(request.email())
                    .setPassword(request.password())
                    .build());
            return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toAuthResponse(grpcResp));
        }, false);
    }

    @PostMapping("/api/v1/auth/login")
    @Operation(summary = "Authenticate and obtain a JWT token")
    public Mono<ResponseEntity<TokenResponseDto>> login(@Valid @RequestBody LoginRequestDto request) {
        // Do not retry BCrypt login calls on timeout/saturation to avoid 3x CPU amplification.
        return mapper.callProfileGrpc(() -> {
            var grpcResp = grpc.profileStub().login(LoginRequest.newBuilder()
                    .setEmail(request.email())
                    .setPassword(request.password())
                    .build());
            return ResponseEntity.ok(mapper.toTokenResponse(grpcResp.getTokenInfo()));
        }, false);
    }

    @GetMapping("/api/v1/profiles/me")
    @Operation(summary = "Fetch the currently authenticated user's profile")
    public Mono<ResponseEntity<ProfileResponseDto>> currentProfile(Authentication authentication) {
        return mapper.callProfileGrpc(() -> {
            var grpcResp = grpc.profileStub().getProfile(ProfileRequest.newBuilder()
                    .setEmail(authentication.getName())
                    .build());
            return ResponseEntity.ok(mapper.toProfileResponse(grpcResp.getProfile()));
        }, true);
    }
}
