package com.krrish.expensetracker.profile_service.controller;

import com.krrish.expensetracker.profile_service.dto.AuthHttpResponse;
import com.krrish.expensetracker.profile_service.dto.LoginHttpRequest;
import com.krrish.expensetracker.profile_service.dto.ProfileHttpResponse;
import com.krrish.expensetracker.profile_service.dto.RegisterHttpRequest;
import com.krrish.expensetracker.profile_service.dto.TokenHttpResponse;
import com.krrish.expensetracker.profile_service.service.ProfileMapper;
import com.krrish.expensetracker.profile_service.service.ProfileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import org.springframework.security.access.AccessDeniedException;

/**
 * REST API controller exposing profile registration, login, and profile retrieval.
 */
@RestController
@RequestMapping("/api/v1/profiles")
@RequiredArgsConstructor
@Tag(name = "Profiles", description = "User registration, authentication, and profile lookup")
public class ProfileController {

    private final ProfileService profileService;
    private final ProfileMapper profileMapper;

    @PostMapping("/register")
    @Operation(summary = "Register a new user profile")
    public ResponseEntity<AuthHttpResponse> register(@Valid @RequestBody RegisterHttpRequest request) {
        var result = profileService.register(request.fullName(), request.email(), request.password());
        return ResponseEntity.status(HttpStatus.CREATED).body(profileMapper.toHttp(result));
    }

    @PostMapping("/login")
    @Operation(summary = "Authenticate and obtain a JWT token")
    public ResponseEntity<TokenHttpResponse> login(@Valid @RequestBody LoginHttpRequest request) {
        var token = profileService.login(request.email(), request.password());
        return ResponseEntity.ok(profileMapper.toHttp(token));
    }

    @GetMapping("/me")
    @Operation(summary = "Get the currently authenticated user's profile")
    public ResponseEntity<ProfileHttpResponse> getCurrentProfile(Authentication authentication) {
        var profile = profileService.getProfileByEmail(authentication.getName());
        return ResponseEntity.ok(profileMapper.toHttp(profile));
    }

    @GetMapping("/{email}")
    @Operation(summary = "Get an active user profile by email")
    public ResponseEntity<ProfileHttpResponse> getProfileByEmail(
            @PathVariable String email,
            Authentication authentication
    ) {
        if (authentication == null || !authentication.getName().equalsIgnoreCase(email.trim())) {
            throw new AccessDeniedException("Cannot access another user's account");
        }
        var profile = profileService.getProfileByEmail(email);
        return ResponseEntity.ok(profileMapper.toHttp(profile));
    }
}
