package com.krrish.expensetracker.profile_service.controller;

import com.krrish.expensetracker.profile_service.config.JwtProperties;
import com.krrish.expensetracker.profile_service.config.SecurityConfig;
import com.krrish.expensetracker.profile_service.repository.ProfileRepository;
import com.krrish.expensetracker.profile_service.security.JwtAuthenticationFilter;
import com.krrish.expensetracker.profile_service.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = JwksController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class, JwksControllerTest.TestJwtConfig.class})
class JwksControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProfileRepository profileRepository;

    @Test
    void jwksEndpointIsPublicAndExposesOnlyEd25519PublicKeyFields() throws Exception {
        mockMvc.perform(get("/.well-known/jwks.json"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=300, public"))
                .andExpect(jsonPath("$.keys[0].kty").value("OKP"))
                .andExpect(jsonPath("$.keys[0].crv").value("Ed25519"))
                .andExpect(jsonPath("$.keys[0].kid").value("ed25519-test-v1"))
                .andExpect(jsonPath("$.keys[0].use").value("sig"))
                .andExpect(jsonPath("$.keys[0].alg").value("EdDSA"))
                .andExpect(jsonPath("$.keys[0].x").isString())
                .andExpect(jsonPath("$.keys[0].d").doesNotExist());
    }

    @TestConfiguration
    static class TestJwtConfig {
        @Bean
        JwtService jwtService() {
            JwtProperties props = new JwtProperties();
            props.setAlgorithm("EdDSA");
            props.setActiveKeyId("ed25519-test-v1");
            props.getEddsa().setAutoGenerate(true);
            props.getEddsa().setJwksCacheMaxAgeSeconds(300L);
            return new JwtService(props);
        }
    }
}
