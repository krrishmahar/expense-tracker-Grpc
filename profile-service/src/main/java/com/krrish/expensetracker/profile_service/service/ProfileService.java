package com.krrish.expensetracker.profile_service.service;

import com.krrish.expensetracker.profile_service.entity.ProfileEntity;
import com.krrish.expensetracker.profile_service.exception.InvalidCredentialsException;
import com.krrish.expensetracker.profile_service.exception.ProfileAlreadyExistsException;
import com.krrish.expensetracker.profile_service.exception.ProfileNotFoundException;
import com.krrish.expensetracker.profile_service.repository.ProfileRepository;
import com.krrish.expensetracker.profile_service.security.JwtService;
import com.krrish.expensetracker.profile_service.security.JwtService.TokenDetails;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/**
 * Core domain operations for user registration, login, and profile retrieval.
 */
@Service
@RequiredArgsConstructor
public class ProfileService {

    private final ProfileRepository profileRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    /**
     * Registers a new user profile and returns an auth token alongside the created profile.
     */
    @Transactional
    public AuthResult register(String fullName, String email, String rawPassword) {
        String cleanName = requireNonBlank(fullName, "fullName");
        String normalizedEmail = normalizeEmail(requireNonBlank(email, "email"));
        String cleanPassword = requireNonBlank(rawPassword, "password");
        if (cleanPassword.length() < 6) {
            throw new IllegalArgumentException("password must be at least 6 characters");
        }

        if (profileRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ProfileAlreadyExistsException(normalizedEmail);
        }

        ProfileEntity entity = ProfileEntity.builder()
                .fullName(cleanName)
                .email(normalizedEmail)
                .passwordHash(passwordEncoder.encode(cleanPassword))
                .isActive(true)
                .build();

        ProfileEntity saved = profileRepository.save(entity);
        TokenDetails token = jwtService.generateToken(saved);
        return new AuthResult(token, saved);
    }

    /**
     * Authenticates a user by email and password and issues a signed JWT.
     */
    @Transactional(readOnly = true)
    public TokenDetails login(String email, String rawPassword) {
        String normalizedEmail = normalizeEmail(requireNonBlank(email, "email"));
        String cleanPassword = requireNonBlank(rawPassword, "password");

        ProfileEntity profile = profileRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new InvalidCredentialsException("Invalid email or password"));

        if (!profile.isActive() || profile.getDeletedAt() != null) {
            throw new InvalidCredentialsException("Account is inactive");
        }

        if (!passwordEncoder.matches(cleanPassword, profile.getPasswordHash())) {
            throw new InvalidCredentialsException("Invalid email or password");
        }

        return jwtService.generateToken(profile);
    }

    /**
     * Fetches an active user profile by email address.
     */
    @Transactional(readOnly = true)
    public ProfileEntity getProfileByEmail(String email) {
        String normalizedEmail = normalizeEmail(requireNonBlank(email, "email"));
        return profileRepository.findByEmailIgnoreCase(normalizedEmail)
                .filter(profile -> profile.isActive() && profile.getDeletedAt() == null)
                .orElseThrow(() -> new ProfileNotFoundException(normalizedEmail));
    }

    private static String normalizeEmail(String email) {
        String trimmed = email.trim().toLowerCase(Locale.ROOT);
        if (!trimmed.contains("@")) {
            throw new IllegalArgumentException("email must be a valid email address");
        }
        return trimmed;
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return value.trim();
    }

    public record AuthResult(TokenDetails tokenDetails, ProfileEntity profile) {
    }
}
