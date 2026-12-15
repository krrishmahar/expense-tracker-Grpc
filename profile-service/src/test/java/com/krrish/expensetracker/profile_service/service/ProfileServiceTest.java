package com.krrish.expensetracker.profile_service.service;

import com.krrish.expensetracker.profile_service.config.JwtProperties;
import com.krrish.expensetracker.profile_service.entity.ProfileEntity;
import com.krrish.expensetracker.profile_service.exception.InvalidCredentialsException;
import com.krrish.expensetracker.profile_service.exception.ProfileAlreadyExistsException;
import com.krrish.expensetracker.profile_service.exception.ProfileNotFoundException;
import com.krrish.expensetracker.profile_service.repository.ProfileRepository;
import com.krrish.expensetracker.profile_service.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProfileServiceTest {

    @Mock
    private ProfileRepository profileRepository;

    private PasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private ProfileService profileService;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        JwtProperties props = new JwtProperties();
        props.setSecret("test-jwt-secret-key-at-least-32-bytes-long");
        props.setExpirationMs(60_000L);
        jwtService = new JwtService(props);
        profileService = new ProfileService(profileRepository, passwordEncoder, jwtService);
    }

    @Test
    void registerNormalizesEmailHashesPasswordAndIssuesToken() {
        when(profileRepository.existsByEmailIgnoreCase("alice@example.com")).thenReturn(false);
        when(profileRepository.save(any(ProfileEntity.class))).thenAnswer(inv -> {
            ProfileEntity entity = inv.getArgument(0);
            entity.setId(UUID.randomUUID());
            entity.setCreatedAt(Instant.now());
            return entity;
        });

        ProfileService.AuthResult result = profileService.register("Alice", "  ALICE@example.com ", "secret123");
        assertThat(result.profile().getEmail()).isEqualTo("alice@example.com");
        assertThat(passwordEncoder.matches("secret123", result.profile().getPasswordHash())).isTrue();
        assertThat(jwtService.extractEmailIfValid(result.tokenDetails().token())).isEqualTo("alice@example.com");
    }

    @Test
    void registerRejectsDuplicateEmail() {
        when(profileRepository.existsByEmailIgnoreCase("alice@example.com")).thenReturn(true);

        assertThatThrownBy(() -> profileService.register("Alice", "alice@example.com", "secret123"))
                .isInstanceOf(ProfileAlreadyExistsException.class);
    }

    @Test
    void loginRejectsWrongPasswordAndInactiveAccount() {
        ProfileEntity active = ProfileEntity.builder()
                .id(UUID.randomUUID())
                .fullName("Alice")
                .email("alice@example.com")
                .passwordHash(passwordEncoder.encode("secret123"))
                .isActive(true)
                .build();
        when(profileRepository.findByEmailIgnoreCase("alice@example.com")).thenReturn(Optional.of(active));

        assertThat(profileService.login("alice@example.com", "secret123").token()).isNotBlank();
        assertThatThrownBy(() -> profileService.login("alice@example.com", "wrong"))
                .isInstanceOf(InvalidCredentialsException.class);

        active.setActive(false);
        assertThatThrownBy(() -> profileService.login("alice@example.com", "secret123"))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void getProfileByEmailThrowsWhenMissingOrDeleted() {
        ProfileEntity deleted = ProfileEntity.builder()
                .id(UUID.randomUUID())
                .email("gone@example.com")
                .isActive(true)
                .deletedAt(Instant.now())
                .build();
        when(profileRepository.findByEmailIgnoreCase("gone@example.com")).thenReturn(Optional.of(deleted));
        when(profileRepository.findByEmailIgnoreCase("missing@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> profileService.getProfileByEmail("gone@example.com"))
                .isInstanceOf(ProfileNotFoundException.class);
        assertThatThrownBy(() -> profileService.getProfileByEmail("missing@example.com"))
                .isInstanceOf(ProfileNotFoundException.class);
    }
}
