package com.krrish.expensetracker.api_gateway.smoke;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Fast Spring Boot smoke test verifying that api-gateway starts, Actuator health probes
 * respond UP, and critical endpoints enforce expected routing/authentication behavior.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "eureka.client.enabled=false",
                "app.jwt.algorithm=HS256",
                "app.jwt.secret=smoke-test-jwt-secret-key-at-least-32-bytes",
                "app.rate-limit.enabled=false",
                "management.health.redis.enabled=false"
        }
)
@AutoConfigureWebTestClient
class ApiGatewaySmokeTest {

    @Autowired
    private WebTestClient webTestClient;

    @Test
    void healthProbesAndInfoRespondUp() {
        webTestClient.get().uri("/actuator/health")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("UP");

        webTestClient.get().uri("/actuator/health/liveness")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("UP");

        webTestClient.get().uri("/actuator/health/readiness")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("UP");

        webTestClient.get().uri("/actuator/info")
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void criticalProtectedEndpointsAreReachableAndEnforceAuth() {
        for (String path : new String[]{
                "/api/v1/profiles/me",
                "/api/v1/categories",
                "/api/v1/transactions",
                "/api/v1/income",
                "/api/v1/balance"
        }) {
            webTestClient.get().uri(path)
                    .exchange()
                    .expectStatus().isUnauthorized();
        }
    }

    @Test
    void publicAuthEndpointsValidateInputInsteadOfReturning404Or500() {
        webTestClient.post().uri("/api/v1/auth/login")
                .bodyValue("{}")
                .header("Content-Type", "application/json")
                .exchange()
                .expectStatus().isBadRequest();

        webTestClient.post().uri("/api/v1/auth/register")
                .bodyValue("{}")
                .header("Content-Type", "application/json")
                .exchange()
                .expectStatus().isBadRequest();
    }
}
