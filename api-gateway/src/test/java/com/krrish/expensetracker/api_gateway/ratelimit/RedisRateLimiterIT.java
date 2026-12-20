package com.krrish.expensetracker.api_gateway.ratelimit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krrish.expensetracker.api_gateway.grpc.GrpcStubResolver;
import com.krrish.expensetracker.expense.ExpenseServiceGrpc;
import com.krrish.expensetracker.expense.crud.Balance;
import com.krrish.expensetracker.expense.crud.GetBalanceRequest;
import com.krrish.expensetracker.expense.crud.GetBalanceResponse;
import com.krrish.expensetracker.profile.LoginRequest;
import com.krrish.expensetracker.profile.LoginResponse;
import com.krrish.expensetracker.profile.ProfileServiceGrpc;
import com.krrish.expensetracker.profile.TokenInfo;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.cloud.gateway.support.ConfigurationService;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.server.WebHandler;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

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
                "app.rate-limit.enabled=true",
                "app.rate-limit.fail-open=false",
                "app.rate-limit.auth.replenish-rate=1",
                "app.rate-limit.auth.burst-capacity=2",
                "app.rate-limit.read.replenish-rate=1",
                "app.rate-limit.read.burst-capacity=3",
                "app.rate-limit.write.replenish-rate=1",
                "app.rate-limit.write.burst-capacity=3",
                "app.rate-limit.report.replenish-rate=1",
                "app.rate-limit.report.burst-capacity=3",
                "app.rate-limit.api.replenish-rate=1",
                "app.rate-limit.api.burst-capacity=3"
        }
)
@AutoConfigureWebTestClient
@Testcontainers
class RedisRateLimiterIT {

    private static final String SECRET = "test-jwt-secret-key-at-least-32-bytes-long";

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void redisProps(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", REDIS::getFirstMappedPort);
    }

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private RedisTokenBucketRateLimiter customLuaRateLimiter;

    @Autowired
    private ReactiveStringRedisTemplate redisTemplate;

    @Autowired
    @Qualifier("redisRequestRateLimiterScript")
    private RedisScript<List<Long>> gatewayRateLimiterScript;

    @Autowired
    private ConfigurationService configurationService;

    @Autowired
    @Qualifier("ipKeyResolver")
    private KeyResolver ipKeyResolver;

    @Autowired
    @Qualifier("userOrIpKeyResolver")
    private KeyResolver userOrIpKeyResolver;

    @Autowired
    private GatewayRateLimitProperties rateLimitProperties;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private GrpcStubResolver grpcStubResolver;

    @BeforeEach
    void setUp() {
        redisTemplate.getConnectionFactory()
                .getReactiveConnection()
                .serverCommands()
                .flushAll()
                .block();

        var profileStub = mock(ProfileServiceGrpc.ProfileServiceBlockingStub.class);
        when(profileStub.login(any(LoginRequest.class))).thenReturn(
                LoginResponse.newBuilder()
                        .setTokenInfo(TokenInfo.newBuilder().setToken("jwt-token").build())
                        .build()
        );

        var expenseStub = mock(ExpenseServiceGrpc.ExpenseServiceBlockingStub.class);
        when(expenseStub.getBalance(any(GetBalanceRequest.class))).thenReturn(
                GetBalanceResponse.newBuilder()
                        .setBalance(Balance.newBuilder()
                                .setTotalIncome("100.00")
                                .setTotalExpense("25.00")
                                .setNetBalance("75.00")
                                .build())
                        .build()
        );

        when(grpcStubResolver.profileStub()).thenReturn(profileStub);
        when(grpcStubResolver.expenseStub()).thenReturn(expenseStub);
    }

    @Test
    void customOptimalLuaTokenBucketIsAtomicUnderConcurrentBurst() throws Exception {
        String key = RedisTokenBucketRateLimiter.apiUserKey("concurrent-user@example.com");
        int threads = 20;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger allowed = new AtomicInteger();

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new ArrayList<>(threads);
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    var decision = customLuaRateLimiter.allowRequest(key, 5.0, 0.1).block();
                    if (decision != null && decision.allowed()) {
                        allowed.incrementAndGet();
                    }
                    return null;
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> future : futures) {
                future.get(5, TimeUnit.SECONDS);
            }
        }

        assertThat(allowed.get()).isEqualTo(5);
        var rejected = customLuaRateLimiter.allowRequest(key, 5.0, 0.1).block();
        assertThat(rejected).isNotNull();
        assertThat(rejected.allowed()).isFalse();
        assertThat(rejected.retryAfterMs()).isGreaterThan(0L);
    }

    @Test
    void gatewayEnforcesPerIpLimitOnAuthWith429AndIsolatesDifferentIps() {
        String payload = "{\"email\":\"alice@example.com\",\"password\":\"secret123\"}";

        // Burst capacity on /api/v1/auth/** is 2 per IP
        for (int i = 0; i < 2; i++) {
            webTestClient.post()
                    .uri("/api/v1/auth/login")
                    .header("X-Forwarded-For", "203.0.113.10")
                    .header(HttpHeaders.CONTENT_TYPE, "application/json")
                    .bodyValue(payload)
                    .exchange()
                    .expectStatus().isOk();
        }

        // 3rd request from same IP -> 429 Too Many Requests + Retry-After + X-RateLimit-Remaining: 0
        webTestClient.post()
                .uri("/api/v1/auth/login")
                .header("X-Forwarded-For", "203.0.113.10")
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .bodyValue(payload)
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.TOO_MANY_REQUESTS)
                .expectHeader().exists(HttpHeaders.RETRY_AFTER)
                .expectHeader().valueEquals(RedisRateLimiter.REMAINING_HEADER, "0")
                .expectBody()
                .jsonPath("$.status").isEqualTo(429);

        // Distinct IP still has its own bucket
        webTestClient.post()
                .uri("/api/v1/auth/login")
                .header("X-Forwarded-For", "203.0.113.11")
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .bodyValue(payload)
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void multipleGatewayInstancesShareDistributedUserLimitsInRedis() {
        // Simulate 2 independent api-gateway instances sharing the same Redis container
        RedisRateLimiter instanceALimiter = new RedisRateLimiter(redisTemplate, gatewayRateLimiterScript, configurationService);
        RedisRateLimiter instanceBLimiter = new RedisRateLimiter(redisTemplate, gatewayRateLimiterScript, configurationService);
        new GatewayRateLimitConfig(new SimpleObjectProvider<>(instanceALimiter), rateLimitProperties);
        new GatewayRateLimitConfig(new SimpleObjectProvider<>(instanceBLimiter), rateLimitProperties);

        GatewayRateLimitWebFilter filterA = new GatewayRateLimitWebFilter(
                instanceALimiter, ipKeyResolver, userOrIpKeyResolver, rateLimitProperties, objectMapper);
        GatewayRateLimitWebFilter filterB = new GatewayRateLimitWebFilter(
                instanceBLimiter, ipKeyResolver, userOrIpKeyResolver, rateLimitProperties, objectMapper);

        WebHandler okHandler = exchange -> {
            exchange.getResponse().setStatusCode(HttpStatus.OK);
            return Mono.empty();
        };

        WebTestClient gatewayA = WebTestClient.bindToWebHandler(okHandler)
                .webFilter((ex, chain) -> filterA.filter(
                        ex.mutate().principal(Mono.just(() -> "alice@example.com")).build(), chain))
                .build();
        WebTestClient gatewayB = WebTestClient.bindToWebHandler(okHandler)
                .webFilter((ex, chain) -> filterB.filter(
                        ex.mutate().principal(Mono.just(() -> "alice@example.com")).build(), chain))
                .build();

        // API burst capacity is 3 globally for alice@example.com across ALL gateway replicas
        gatewayA.get().uri("/api/v1/balance").exchange().expectStatus().isOk();
        gatewayB.get().uri("/api/v1/balance").exchange().expectStatus().isOk();
        gatewayA.get().uri("/api/v1/balance").exchange().expectStatus().isOk();

        // 4th call (hitting replica B) must be rejected with 429 because Redis state is shared
        gatewayB.get().uri("/api/v1/balance").exchange().expectStatus().isEqualTo(HttpStatus.TOO_MANY_REQUESTS);

        // Also verify full Spring Security JWT -> userOrIpKeyResolver path via main WebTestClient
        String bobJwt = signToken("bob@example.com");
        webTestClient.get()
                .uri("/api/v1/balance")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobJwt)
                .exchange()
                .expectStatus().isOk();
    }

    private static String signToken(String email) {
        return Jwts.builder()
                .subject(email)
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(300)))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }

    private static final class SimpleObjectProvider<T> implements org.springframework.beans.factory.ObjectProvider<T> {
        private final T instance;

        private SimpleObjectProvider(T instance) {
            this.instance = instance;
        }

        @Override
        public T getObject() {
            return instance;
        }

        @Override
        public T getObject(Object... args) {
            return instance;
        }

        @Override
        public T getIfAvailable() {
            return instance;
        }

        @Override
        public T getIfUnique() {
            return instance;
        }
    }
}
