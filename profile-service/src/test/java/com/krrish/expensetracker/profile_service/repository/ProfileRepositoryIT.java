package com.krrish.expensetracker.profile_service.repository;

import com.krrish.expensetracker.profile_service.entity.ProfileEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true"
})
public class ProfileRepositoryIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:18-alpine");

    @Autowired
    private ProfileRepository profileRepository;

    @Test
    public void flywayMigratesAndEnforcesUniqueEmailCaseInsensitiveLookup() {
        String email = "janedoe@example.com";
        String hashedPassword = "hashed";

        ProfileEntity saved = profileRepository.saveAndFlush(ProfileEntity.builder()
                .fullName("Jane Doe")
                .email(email)
                .passwordHash(hashedPassword)
                .createdAt(Instant.now())
                .isActive(true)
                .build()
        );

        assertThat(profileRepository.findByEmailIgnoreCase("JANEDOE@EXAMPLE.com"))
                .isPresent()
                .get()
                .extracting(ProfileEntity::getId)
                .isEqualTo(saved.getId());

        assertThatThrownBy(() ->
                profileRepository.saveAndFlush(ProfileEntity.builder()
                        .fullName("Duplicate")
                        .email(email)
                        .passwordHash(hashedPassword)
                        .createdAt(Instant.now())
                        .isActive(true)
                        .build()
                )).isInstanceOf(DataIntegrityViolationException.class);
    }
}
