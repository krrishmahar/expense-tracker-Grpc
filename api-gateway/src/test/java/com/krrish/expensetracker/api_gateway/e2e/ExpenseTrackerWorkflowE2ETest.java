package com.krrish.expensetracker.api_gateway.e2e;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.protobuf.Timestamp;
import com.krrish.expensetracker.api_gateway.dto.AddIncomeRequestDto;
import com.krrish.expensetracker.api_gateway.dto.CategoryRequestDto;
import com.krrish.expensetracker.api_gateway.dto.GatewayEntryType;
import com.krrish.expensetracker.api_gateway.dto.LoginRequestDto;
import com.krrish.expensetracker.api_gateway.dto.RegisterRequestDto;
import com.krrish.expensetracker.api_gateway.dto.SetIncomeRequestDto;
import com.krrish.expensetracker.api_gateway.dto.TransactionRequestDto;
import com.krrish.expensetracker.api_gateway.grpc.GrpcStubResolver;
import com.krrish.expensetracker.api_gateway.security.JwtService;
import com.krrish.expensetracker.expense.ExpenseServiceGrpc;
import com.krrish.expensetracker.expense.crud.AddIncomeRequest;
import com.krrish.expensetracker.expense.crud.AddIncomeResponse;
import com.krrish.expensetracker.expense.crud.Balance;
import com.krrish.expensetracker.expense.crud.Category;
import com.krrish.expensetracker.expense.crud.CreateCategoryRequest;
import com.krrish.expensetracker.expense.crud.CreateCategoryResponse;
import com.krrish.expensetracker.expense.crud.CreateTransactionRequest;
import com.krrish.expensetracker.expense.crud.CreateTransactionResponse;
import com.krrish.expensetracker.expense.crud.DeleteTransactionRequest;
import com.krrish.expensetracker.expense.crud.DeleteTransactionResponse;
import com.krrish.expensetracker.expense.crud.EntryType;
import com.krrish.expensetracker.expense.crud.GetBalanceRequest;
import com.krrish.expensetracker.expense.crud.GetBalanceResponse;
import com.krrish.expensetracker.expense.crud.GetCategoryRequest;
import com.krrish.expensetracker.expense.crud.GetCategoryResponse;
import com.krrish.expensetracker.expense.crud.GetIncomeRequest;
import com.krrish.expensetracker.expense.crud.GetIncomeResponse;
import com.krrish.expensetracker.expense.crud.GetTransactionRequest;
import com.krrish.expensetracker.expense.crud.GetTransactionResponse;
import com.krrish.expensetracker.expense.crud.Income;
import com.krrish.expensetracker.expense.crud.ListCategoriesRequest;
import com.krrish.expensetracker.expense.crud.ListCategoriesResponse;
import com.krrish.expensetracker.expense.crud.ListTransactionsRequest;
import com.krrish.expensetracker.expense.crud.ListTransactionsResponse;
import com.krrish.expensetracker.expense.crud.SetIncomeRequest;
import com.krrish.expensetracker.expense.crud.SetIncomeResponse;
import com.krrish.expensetracker.expense.crud.Transaction;
import com.krrish.expensetracker.profile.LoginRequest;
import com.krrish.expensetracker.profile.LoginResponse;
import com.krrish.expensetracker.profile.Profile;
import com.krrish.expensetracker.profile.ProfileRequest;
import com.krrish.expensetracker.profile.ProfileResponse;
import com.krrish.expensetracker.profile.ProfileServiceGrpc;
import com.krrish.expensetracker.profile.RegisterRequest;
import com.krrish.expensetracker.profile.RegisterResponse;
import com.krrish.expensetracker.profile.TokenInfo;
import com.sun.net.httpserver.HttpServer;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.EdECPrivateKey;
import java.security.interfaces.EdECPublicKey;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * End-to-end workflow test running the full api-gateway WebFlux stack over real in-process gRPC
 * services and a live Ed25519 JWKS HTTP server (register -> profile -> login -> category ->
 * income -> transaction -> balance -> delete -> cross-user isolation -> EdDSA key rotation).
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "eureka.client.enabled=false",
                "app.jwt.algorithm=EdDSA",
                "app.jwt.jwks.cache-ttl=5m",
                "app.jwt.jwks.min-refetch-interval=0s",
                "app.rate-limit.enabled=false"
        }
)
@AutoConfigureWebTestClient
class ExpenseTrackerWorkflowE2ETest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final KeyPair KP_V1;
    private static final KeyPair KP_V2;
    private static final HttpServer JWKS_SERVER;
    private static final AtomicReference<String> ACTIVE_KID = new AtomicReference<>("ed25519-v1");
    private static final AtomicReference<KeyPair> ACTIVE_KP = new AtomicReference<>();
    private static final AtomicReference<String> JWKS_JSON = new AtomicReference<>();

    private static Server grpcServer;
    private static ManagedChannel grpcChannel;

    static {
        try {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("Ed25519");
            KP_V1 = gen.generateKeyPair();
            KP_V2 = gen.generateKeyPair();
            ACTIVE_KP.set(KP_V1);
            JWKS_JSON.set(buildJwks(Map.of("ed25519-v1", (EdECPublicKey) KP_V1.getPublic())));

            JWKS_SERVER = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            JWKS_SERVER.createContext("/.well-known/jwks.json", ex -> {
                byte[] bytes = JWKS_JSON.get().getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "application/json");
                ex.sendResponseHeaders(200, bytes.length);
                ex.getResponseBody().write(bytes);
                ex.close();
            });
            JWKS_SERVER.start();
        } catch (Exception ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    @DynamicPropertySource
    static void registerJwks(DynamicPropertyRegistry registry) {
        registry.add("app.jwt.jwks.uri",
                () -> "http://127.0.0.1:" + JWKS_SERVER.getAddress().getPort() + "/.well-known/jwks.json");
    }

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private GrpcStubResolver grpcStubResolver;

    @BeforeEach
    void setUp() throws Exception {
        if (grpcServer != null) {
            grpcChannel.shutdownNow();
            grpcServer.shutdownNow();
        }
        ACTIVE_KID.set("ed25519-v1");
        ACTIVE_KP.set(KP_V1);
        JWKS_JSON.set(buildJwks(Map.of("ed25519-v1", (EdECPublicKey) KP_V1.getPublic())));
        if (jwtService.getJwksKeyCache() != null) {
            jwtService.getJwksKeyCache().refreshNow();
        }

        String serverName = InProcessServerBuilder.generateName();
        grpcServer = InProcessServerBuilder.forName(serverName)
                .directExecutor()
                .addService(new InMemoryProfileGrpcService())
                .addService(new InMemoryExpenseGrpcService())
                .build()
                .start();
        grpcChannel = InProcessChannelBuilder.forName(serverName).directExecutor().build();

        var profileStub = ProfileServiceGrpc.newBlockingStub(grpcChannel);
        var expenseStub = ExpenseServiceGrpc.newBlockingStub(grpcChannel);
        when(grpcStubResolver.profileStub()).thenReturn(profileStub);
        when(grpcStubResolver.expenseStub()).thenReturn(expenseStub);
    }

    @AfterAll
    static void tearDownAll() {
        if (grpcChannel != null) {
            grpcChannel.shutdownNow();
        }
        if (grpcServer != null) {
            grpcServer.shutdownNow();
        }
        if (JWKS_SERVER != null) {
            JWKS_SERVER.stop(0);
        }
    }

    @Test
    void completeUserWorkflowAcrossProfileCategoryIncomeTransactionBalanceAndKeyRotation() throws Exception {
        // 1. Unauthenticated protected route -> 401
        webTestClient.get().uri("/api/v1/balance").exchange().expectStatus().isUnauthorized();

        // 2. Register Alice -> receives EdDSA JWT with kid=ed25519-v1
        byte[] regBytes = webTestClient.post().uri("/api/v1/auth/register")
                .bodyValue(new RegisterRequestDto("Alice", "alice@example.com", "StrongPass123!"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody().returnResult().getResponseBody();
        JsonNode regJson = MAPPER.readTree(regBytes);
        String aliceToken = regJson.path("token").path("token").asText();
        assertThat(aliceToken).isNotBlank();
        assertThat(decodeHeader(aliceToken)).contains("\"alg\":\"EdDSA\"").contains("\"kid\":\"ed25519-v1\"");

        // 3. Fetch profile via /api/v1/profiles/me
        webTestClient.get().uri("/api/v1/profiles/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.email").isEqualTo("alice@example.com")
                .jsonPath("$.fullName").isEqualTo("Alice");

        // 4. Login issues fresh token
        byte[] loginBytes = webTestClient.post().uri("/api/v1/auth/login")
                .bodyValue(new LoginRequestDto("alice@example.com", "StrongPass123!"))
                .exchange()
                .expectStatus().isOk()
                .expectBody().returnResult().getResponseBody();
        String aliceLoginToken = MAPPER.readTree(loginBytes).path("token").asText();
        assertThat(aliceLoginToken).isNotBlank();

        // 5. Create & list category
        byte[] catBytes = webTestClient.post().uri("/api/v1/categories")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceLoginToken)
                .bodyValue(new CategoryRequestDto("Groceries", GatewayEntryType.EXPENSE))
                .exchange()
                .expectStatus().isCreated()
                .expectBody().returnResult().getResponseBody();
        String categoryId = MAPPER.readTree(catBytes).path("id").asText();

        webTestClient.get().uri("/api/v1/categories")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceLoginToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].id").isEqualTo(categoryId)
                .jsonPath("$[0].name").isEqualTo("Groceries");

        // 6. Set base income (5000.00) and add income (1000.00) -> 6000.00
        webTestClient.put().uri("/api/v1/income")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceLoginToken)
                .bodyValue(new SetIncomeRequestDto(new BigDecimal("5000.00")))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.amount").isEqualTo(5000.0);

        webTestClient.post().uri("/api/v1/income/add")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceLoginToken)
                .bodyValue(new AddIncomeRequestDto(new BigDecimal("1000.00")))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.amount").isEqualTo(6000.0);

        // 7. Create expense transaction (1250.50) and list it
        byte[] txBytes = webTestClient.post().uri("/api/v1/transactions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceLoginToken)
                .bodyValue(new TransactionRequestDto(
                        new BigDecimal("1250.50"),
                        categoryId,
                        GatewayEntryType.EXPENSE,
                        "Monthly groceries",
                        Instant.now()
                ))
                .exchange()
                .expectStatus().isCreated()
                .expectBody().returnResult().getResponseBody();
        String txId = MAPPER.readTree(txBytes).path("id").asText();

        webTestClient.get().uri("/api/v1/transactions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceLoginToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].id").isEqualTo(txId);

        // 8. Verify computed balance: 6000.00 - 1250.50 = 4749.50
        webTestClient.get().uri("/api/v1/balance")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceLoginToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.totalIncome").isEqualTo(6000.0)
                .jsonPath("$.totalExpense").isEqualTo(1250.5)
                .jsonPath("$.netBalance").isEqualTo(4749.5);

        // 9. Rotate issuer key to ed25519-v2 (keeping ed25519-v1 in JWKS overlap window)
        ACTIVE_KID.set("ed25519-v2");
        ACTIVE_KP.set(KP_V2);
        JWKS_JSON.set(buildJwks(Map.of(
                "ed25519-v2", (EdECPublicKey) KP_V2.getPublic(),
                "ed25519-v1", (EdECPublicKey) KP_V1.getPublic()
        )));

        byte[] bobRegBytes = webTestClient.post().uri("/api/v1/auth/register")
                .bodyValue(new RegisterRequestDto("Bob", "bob@example.com", "StrongPass123!"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody().returnResult().getResponseBody();
        String bobToken = MAPPER.readTree(bobRegBytes).path("token").path("token").asText();
        assertThat(decodeHeader(bobToken)).contains("\"kid\":\"ed25519-v2\"");

        // Both v1 (Alice) and v2 (Bob) work simultaneously during overlap window
        webTestClient.get().uri("/api/v1/profiles/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceLoginToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.email").isEqualTo("alice@example.com");

        // Cross-user isolation: Bob cannot read Alice's category or transaction
        webTestClient.get().uri("/api/v1/categories/{id}", categoryId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken)
                .exchange()
                .expectStatus().isNotFound();
        webTestClient.get().uri("/api/v1/transactions/{id}", txId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken)
                .exchange()
                .expectStatus().isNotFound();

        // Unknown kid rejected -> 401
        String bogusToken = Jwts.builder()
                .header().keyId("bogus-kid").and()
                .subject("alice@example.com")
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(300)))
                .signWith((EdECPrivateKey) KP_V2.getPrivate(), Jwts.SIG.EdDSA)
                .compact();
        webTestClient.get().uri("/api/v1/balance")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + bogusToken)
                .exchange()
                .expectStatus().isUnauthorized();

        // 10. Delete transaction and verify balance resets to 6000.00
        webTestClient.delete().uri("/api/v1/transactions/{id}", txId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceLoginToken)
                .exchange()
                .expectStatus().isNoContent();

        webTestClient.get().uri("/api/v1/balance")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceLoginToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.totalIncome").isEqualTo(6000.0)
                .jsonPath("$.totalExpense").isEqualTo(0.0)
                .jsonPath("$.netBalance").isEqualTo(6000.0);
    }

    private static String buildJwks(Map<String, EdECPublicKey> keys) throws Exception {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map.Entry<String, EdECPublicKey> entry : keys.entrySet()) {
            byte[] encoded = entry.getValue().getEncoded();
            byte[] rawX = Arrays.copyOfRange(encoded, encoded.length - 32, encoded.length);
            Map<String, Object> jwk = new LinkedHashMap<>();
            jwk.put("kty", "OKP");
            jwk.put("crv", "Ed25519");
            jwk.put("kid", entry.getKey());
            jwk.put("use", "sig");
            jwk.put("alg", "EdDSA");
            jwk.put("x", Base64.getUrlEncoder().withoutPadding().encodeToString(rawX));
            list.add(jwk);
        }
        return MAPPER.writeValueAsString(Map.of("keys", list));
    }

    private static String decodeHeader(String jwt) {
        return new String(Base64.getUrlDecoder().decode(jwt.split("\\.")[0]), StandardCharsets.UTF_8);
    }

    private static TokenInfo issueToken(String email, String profileId, String fullName) {
        Instant now = Instant.now();
        Instant exp = now.plusSeconds(3600);
        String jwt = Jwts.builder()
                .header().keyId(ACTIVE_KID.get()).and()
                .subject(email)
                .claim("profileId", profileId)
                .claim("fullName", fullName)
                .issuedAt(Date.from(now))
                .expiration(Date.from(exp))
                .signWith((EdECPrivateKey) ACTIVE_KP.get().getPrivate(), Jwts.SIG.EdDSA)
                .compact();
        return TokenInfo.newBuilder()
                .setToken(jwt)
                .setIssuedAt(Timestamp.newBuilder().setSeconds(now.getEpochSecond()))
                .setExpiredAt(Timestamp.newBuilder().setSeconds(exp.getEpochSecond()))
                .build();
    }

    private static final class InMemoryProfileGrpcService extends ProfileServiceGrpc.ProfileServiceImplBase {
        private final Map<String, Profile> profiles = new ConcurrentHashMap<>();
        private final Map<String, String> passwords = new ConcurrentHashMap<>();

        @Override
        public void register(RegisterRequest req, StreamObserver<RegisterResponse> obs) {
            String email = req.getEmail().trim().toLowerCase();
            if (profiles.containsKey(email)) {
                obs.onError(Status.ALREADY_EXISTS.withDescription("Email already registered").asRuntimeException());
                return;
            }
            Profile profile = Profile.newBuilder()
                    .setProfileId(UUID.randomUUID().toString())
                    .setFullName(req.getFullName())
                    .setEmail(email)
                    .setCreatedAt(Timestamp.newBuilder().setSeconds(Instant.now().getEpochSecond()))
                    .setIsActive(true)
                    .build();
            profiles.put(email, profile);
            passwords.put(email, req.getPassword());
            obs.onNext(RegisterResponse.newBuilder()
                    .setProfile(profile)
                    .setToken(issueToken(email, profile.getProfileId(), profile.getFullName()))
                    .build());
            obs.onCompleted();
        }

        @Override
        public void login(LoginRequest req, StreamObserver<LoginResponse> obs) {
            String email = req.getEmail().trim().toLowerCase();
            Profile profile = profiles.get(email);
            if (profile == null || !req.getPassword().equals(passwords.get(email))) {
                obs.onError(Status.UNAUTHENTICATED.withDescription("Invalid credentials").asRuntimeException());
                return;
            }
            obs.onNext(LoginResponse.newBuilder()
                    .setTokenInfo(issueToken(email, profile.getProfileId(), profile.getFullName()))
                    .build());
            obs.onCompleted();
        }

        @Override
        public void getProfile(ProfileRequest req, StreamObserver<ProfileResponse> obs) {
            Profile profile = profiles.get(req.getEmail().trim().toLowerCase());
            if (profile == null) {
                obs.onError(Status.NOT_FOUND.withDescription("Profile not found").asRuntimeException());
                return;
            }
            obs.onNext(ProfileResponse.newBuilder().setProfile(profile).build());
            obs.onCompleted();
        }
    }

    private static final class InMemoryExpenseGrpcService extends ExpenseServiceGrpc.ExpenseServiceImplBase {
        private final Map<String, Category> categories = new ConcurrentHashMap<>();
        private final Map<String, Transaction> transactions = new ConcurrentHashMap<>();
        private final Map<String, BigDecimal> income = new ConcurrentHashMap<>();

        @Override
        public void createCategory(CreateCategoryRequest req, StreamObserver<CreateCategoryResponse> obs) {
            Category c = req.getCategory().toBuilder().setCategoryId(UUID.randomUUID().toString()).build();
            categories.put(c.getCategoryId(), c);
            obs.onNext(CreateCategoryResponse.newBuilder().setCategory(c).build());
            obs.onCompleted();
        }

        @Override
        public void listCategories(ListCategoriesRequest req, StreamObserver<ListCategoriesResponse> obs) {
            var list = categories.values().stream()
                    .filter(c -> c.getOwnerEmail().equalsIgnoreCase(req.getOwnerEmail()))
                    .toList();
            obs.onNext(ListCategoriesResponse.newBuilder().addAllCategories(list).build());
            obs.onCompleted();
        }

        @Override
        public void getCategory(GetCategoryRequest req, StreamObserver<GetCategoryResponse> obs) {
            Category c = categories.get(req.getCategoryId());
            if (c == null || !c.getOwnerEmail().equalsIgnoreCase(req.getOwnerEmail())) {
                obs.onError(Status.NOT_FOUND.withDescription("Category not found").asRuntimeException());
                return;
            }
            obs.onNext(GetCategoryResponse.newBuilder().setCategory(c).build());
            obs.onCompleted();
        }

        @Override
        public void setIncome(SetIncomeRequest req, StreamObserver<SetIncomeResponse> obs) {
            BigDecimal amount = new BigDecimal(req.getAmount()).setScale(2, RoundingMode.HALF_UP);
            income.put(req.getOwnerEmail(), amount);
            obs.onNext(SetIncomeResponse.newBuilder().setIncome(incomeProto(req.getOwnerEmail(), amount)).build());
            obs.onCompleted();
        }

        @Override
        public void addIncome(AddIncomeRequest req, StreamObserver<AddIncomeResponse> obs) {
            BigDecimal updated = income.getOrDefault(req.getOwnerEmail(), BigDecimal.ZERO)
                    .add(new BigDecimal(req.getAmount()))
                    .setScale(2, RoundingMode.HALF_UP);
            income.put(req.getOwnerEmail(), updated);
            obs.onNext(AddIncomeResponse.newBuilder().setIncome(incomeProto(req.getOwnerEmail(), updated)).build());
            obs.onCompleted();
        }

        @Override
        public void getIncome(GetIncomeRequest req, StreamObserver<GetIncomeResponse> obs) {
            BigDecimal current = income.getOrDefault(req.getOwnerEmail(), BigDecimal.ZERO);
            obs.onNext(GetIncomeResponse.newBuilder().setIncome(incomeProto(req.getOwnerEmail(), current)).build());
            obs.onCompleted();
        }

        @Override
        public void createTransaction(CreateTransactionRequest req, StreamObserver<CreateTransactionResponse> obs) {
            Transaction tx = req.getTransaction().toBuilder()
                    .setTransactionId(UUID.randomUUID().toString())
                    .build();
            transactions.put(tx.getTransactionId(), tx);
            obs.onNext(CreateTransactionResponse.newBuilder().setTransaction(tx).build());
            obs.onCompleted();
        }

        @Override
        public void listTransactions(ListTransactionsRequest req, StreamObserver<ListTransactionsResponse> obs) {
            var list = transactions.values().stream()
                    .filter(t -> t.getOwnerEmail().equalsIgnoreCase(req.getOwnerEmail()))
                    .toList();
            obs.onNext(ListTransactionsResponse.newBuilder().addAllTransactions(list).build());
            obs.onCompleted();
        }

        @Override
        public void getTransaction(GetTransactionRequest req, StreamObserver<GetTransactionResponse> obs) {
            Transaction tx = transactions.get(req.getTransactionId());
            if (tx == null || !tx.getOwnerEmail().equalsIgnoreCase(req.getOwnerEmail())) {
                obs.onError(Status.NOT_FOUND.withDescription("Transaction not found").asRuntimeException());
                return;
            }
            obs.onNext(GetTransactionResponse.newBuilder().setTransaction(tx).build());
            obs.onCompleted();
        }

        @Override
        public void deleteTransaction(DeleteTransactionRequest req, StreamObserver<DeleteTransactionResponse> obs) {
            Transaction tx = transactions.get(req.getTransactionId());
            if (tx == null || !tx.getOwnerEmail().equalsIgnoreCase(req.getOwnerEmail())) {
                obs.onError(Status.NOT_FOUND.withDescription("Transaction not found").asRuntimeException());
                return;
            }
            transactions.remove(req.getTransactionId());
            obs.onNext(DeleteTransactionResponse.newBuilder().setSuccess(true).build());
            obs.onCompleted();
        }

        @Override
        public void getBalance(GetBalanceRequest req, StreamObserver<GetBalanceResponse> obs) {
            BigDecimal baseIncome = income.getOrDefault(req.getOwnerEmail(), BigDecimal.ZERO);
            BigDecimal txIncome = transactions.values().stream()
                    .filter(t -> t.getOwnerEmail().equalsIgnoreCase(req.getOwnerEmail()) && t.getType() == EntryType.INCOME)
                    .map(t -> new BigDecimal(t.getAmount()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal txExpense = transactions.values().stream()
                    .filter(t -> t.getOwnerEmail().equalsIgnoreCase(req.getOwnerEmail()) && t.getType() == EntryType.EXPENSE)
                    .map(t -> new BigDecimal(t.getAmount()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal totalIncome = baseIncome.add(txIncome).setScale(2, RoundingMode.HALF_UP);
            BigDecimal totalExpense = txExpense.setScale(2, RoundingMode.HALF_UP);
            BigDecimal net = totalIncome.subtract(totalExpense).setScale(2, RoundingMode.HALF_UP);

            obs.onNext(GetBalanceResponse.newBuilder()
                    .setBalance(Balance.newBuilder()
                            .setTotalIncome(totalIncome.toPlainString())
                            .setTotalExpense(totalExpense.toPlainString())
                            .setNetBalance(net.toPlainString()))
                    .build());
            obs.onCompleted();
        }

        private static Income incomeProto(String owner, BigDecimal amount) {
            return Income.newBuilder()
                    .setOwnerEmail(owner)
                    .setAmount(amount.setScale(2, RoundingMode.HALF_UP).toPlainString())
                    .setUpdatedAt(Timestamp.newBuilder().setSeconds(Instant.now().getEpochSecond()))
                    .build();
        }
    }
}
