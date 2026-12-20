package com.krrish.expensetracker.api_gateway.controller;

import com.krrish.expensetracker.api_gateway.dto.CategoryRequestDto;
import com.krrish.expensetracker.api_gateway.dto.GatewayEntryType;
import com.krrish.expensetracker.api_gateway.dto.RegisterRequestDto;
import com.krrish.expensetracker.api_gateway.grpc.GrpcStubResolver;
import com.krrish.expensetracker.expense.ExpenseServiceGrpc;
import com.krrish.expensetracker.expense.crud.Balance;
import com.krrish.expensetracker.expense.crud.Category;
import com.krrish.expensetracker.expense.crud.CreateCategoryRequest;
import com.krrish.expensetracker.expense.crud.CreateCategoryResponse;
import com.krrish.expensetracker.expense.crud.EntryType;
import com.krrish.expensetracker.expense.crud.GetBalanceRequest;
import com.krrish.expensetracker.expense.crud.GetBalanceResponse;
import com.krrish.expensetracker.profile.LoginRequest;
import com.krrish.expensetracker.profile.LoginResponse;
import com.krrish.expensetracker.profile.Profile;
import com.krrish.expensetracker.profile.ProfileServiceGrpc;
import com.krrish.expensetracker.profile.RegisterRequest;
import com.krrish.expensetracker.profile.RegisterResponse;
import com.krrish.expensetracker.profile.TokenInfo;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.grpc.Status;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "eureka.client.enabled=false",
                "app.jwt.algorithm=HS256",
                "app.jwt.secret=test-jwt-secret-key-at-least-32-bytes-long",
                "app.rate-limit.enabled=false"
        }
)
@AutoConfigureWebTestClient
class GatewayWebFluxTest {

    private static final String SECRET = "test-jwt-secret-key-at-least-32-bytes-long";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @MockitoBean
    private GrpcStubResolver grpcStubResolver;

    private ProfileServiceGrpc.ProfileServiceBlockingStub profileStub;
    private ExpenseServiceGrpc.ExpenseServiceBlockingStub expenseStub;

    @BeforeEach
    void setUp() {
        circuitBreakerRegistry.circuitBreaker("expenseService").reset();
        circuitBreakerRegistry.circuitBreaker("profileService").reset();
        profileStub = mock(ProfileServiceGrpc.ProfileServiceBlockingStub.class);
        expenseStub = mock(ExpenseServiceGrpc.ExpenseServiceBlockingStub.class);
        when(grpcStubResolver.profileStub()).thenReturn(profileStub);
        when(grpcStubResolver.expenseStub()).thenReturn(expenseStub);
    }

    @Test
    void unauthenticatedProtectedRouteReturns401() {
        webTestClient.get()
                .uri("/api/v1/categories")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void publicRegisterWorksWithoutJwt() {
        String id = UUID.randomUUID().toString();
        when(profileStub.register(any(RegisterRequest.class))).thenReturn(
                RegisterResponse.newBuilder()
                        .setToken(TokenInfo.newBuilder().setToken("jwt-token").build())
                        .setProfile(Profile.newBuilder()
                                .setProfileId(id)
                                .setFullName("Alice")
                                .setEmail("alice@example.com")
                                .setIsActive(true)
                                .build())
                        .build()
        );

        webTestClient.post()
                .uri("/api/v1/auth/register")
                .bodyValue(new RegisterRequestDto("Alice", "alice@example.com", "secret123"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.token.token").isEqualTo("jwt-token")
                .jsonPath("$.profile.email").isEqualTo("alice@example.com");
    }

    @Test
    void authenticatedCategoryAndBalanceDelegateToGrpcWithJwtEmail() {
        String token = signToken("alice@example.com");
        String catId = UUID.randomUUID().toString();

        when(expenseStub.createCategory(any(CreateCategoryRequest.class))).thenAnswer(inv -> {
            CreateCategoryRequest req = inv.getArgument(0);
            return CreateCategoryResponse.newBuilder()
                    .setCategory(Category.newBuilder()
                            .setCategoryId(catId)
                            .setName(req.getCategory().getName())
                            .setType(EntryType.EXPENSE)
                            .setOwnerEmail(req.getCategory().getOwnerEmail())
                            .build())
                    .build();
        });

        webTestClient.post()
                .uri("/api/v1/categories")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .bodyValue(new CategoryRequestDto("Food", GatewayEntryType.EXPENSE))
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.id").isEqualTo(catId)
                .jsonPath("$.name").isEqualTo("Food");

        when(expenseStub.getBalance(GetBalanceRequest.newBuilder().setOwnerEmail("alice@example.com").build()))
                .thenReturn(GetBalanceResponse.newBuilder()
                        .setBalance(Balance.newBuilder()
                                .setTotalIncome("5000.00")
                                .setTotalExpense("1250.50")
                                .setNetBalance("3749.50")
                                .build())
                        .build());

        webTestClient.get()
                .uri("/api/v1/balance")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.netBalance").isEqualTo(3749.5);
    }

    @Test
    void grpcStatusMapsToHttpStatus() {
        String token = signToken("alice@example.com");
        when(expenseStub.getBalance(any(GetBalanceRequest.class)))
                .thenThrow(Status.NOT_FOUND.withDescription("Missing balance").asRuntimeException());

        webTestClient.get()
                .uri("/api/v1/balance")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.message").isEqualTo("Missing balance");
    }

    @Test
    void expenseFailuresTripExpenseCircuitBreakerWithoutAffectingProfileService() {
        String token = signToken("alice@example.com");
        when(expenseStub.createCategory(any(CreateCategoryRequest.class)))
                .thenThrow(Status.UNAVAILABLE.withDescription("expense-service down").asRuntimeException());
        when(profileStub.login(any(LoginRequest.class)))
                .thenReturn(LoginResponse.newBuilder()
                        .setTokenInfo(TokenInfo.newBuilder().setToken("healthy-jwt").build())
                        .build());

        // 5 failing calls (minimumNumberOfCalls=5, failureRateThreshold=50) trip expenseService to OPEN
        for (int i = 0; i < 5; i++) {
            webTestClient.post()
                    .uri("/api/v1/categories")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .bodyValue(new CategoryRequestDto("Food", GatewayEntryType.EXPENSE))
                    .exchange()
                    .expectStatus().isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        }

        assertThat(circuitBreakerRegistry.circuitBreaker("expenseService").getState())
                .isEqualTo(CircuitBreaker.State.OPEN);

        // Next call fast-fails with CallNotPermittedException -> 503 circuit-open message
        webTestClient.post()
                .uri("/api/v1/categories")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .bodyValue(new CategoryRequestDto("Food", GatewayEntryType.EXPENSE))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.SERVICE_UNAVAILABLE)
                .expectBody()
                .jsonPath("$.message").isEqualTo("Downstream service temporarily unavailable (circuit open)");

        // Profile service remains isolated and healthy
        webTestClient.post()
                .uri("/api/v1/auth/login")
                .bodyValue(new com.krrish.expensetracker.api_gateway.dto.LoginRequestDto("alice@example.com", "secret123"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.token").isEqualTo("healthy-jwt");
    }

    private static String signToken(String email) {
        return Jwts.builder()
                .subject(email)
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(300)))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }
}
