package com.krrish.expensetracker.profile_service.controller;

import com.krrish.expensetracker.profile_service.config.SecurityConfig;
import com.krrish.expensetracker.profile_service.entity.ProfileEntity;
import com.krrish.expensetracker.profile_service.exception.GlobalRestExceptionHandler;
import com.krrish.expensetracker.profile_service.repository.ProfileRepository;
import com.krrish.expensetracker.profile_service.security.JwtAuthenticationFilter;
import com.krrish.expensetracker.profile_service.security.JwtService;
import com.krrish.expensetracker.profile_service.service.ProfileMapper;
import com.krrish.expensetracker.profile_service.service.ProfileService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = ProfileController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class, ProfileMapper.class, GlobalRestExceptionHandler.class})
@TestPropertySource(properties = "springdoc.swagger-ui.enabled=false")
class ProfileControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProfileService profileService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private ProfileRepository profileRepository;

    @Test
    @WithMockUser(username = "alice@example.com")
    void getProfileByEmailAllowsOwnerCaseInsensitively() throws Exception {
        UUID id = UUID.randomUUID();
        when(profileService.getProfileByEmail("ALICE@example.com")).thenReturn(
                ProfileEntity.builder()
                        .id(id)
                        .fullName("Alice")
                        .email("alice@example.com")
                        .passwordHash("hashed")
                        .createdAt(Instant.now())
                        .isActive(true)
                        .build()
        );

        mockMvc.perform(get("/api/v1/profiles/ALICE@example.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("alice@example.com"));
    }

    @Test
    @WithMockUser(username = "alice@example.com")
    void getProfileByEmailRejectsOtherUsersWith403() throws Exception {
        mockMvc.perform(get("/api/v1/profiles/bob@example.com"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void swaggerIsDeniedWhenDisabled() throws Exception {
        mockMvc.perform(get("/swagger-ui.html"))
                .andExpect(status().isForbidden());
    }
}
