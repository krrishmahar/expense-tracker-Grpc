# Expense Tracker DevOps Implementation Roadmap

## 1. Executive summary

This repository is a Java 21 / Spring Boot 3.5.16 / Spring Cloud 2025.0.3 microservices application with four deployable services (`eureka-service`, `api-gateway`, `profile-service`, `expense-service`) and one shared Protobuf/gRPC library (`grpc-contracts`).

Application implementation and Phase 6 baseline containerization/CI are complete:

- **Completed:** Multi-module Maven reactor, shared Protobuf/gRPC contracts (17 RPCs across `ProfileService` and `ExpenseService`), `profile-service` (REST + gRPC + Flyway + PostgreSQL), `expense-service` (REST + 14 gRPC RPCs + Flyway + PostgreSQL), `api-gateway` (WebFlux REST-to-gRPC facade + JWT edge verification + Eureka `grpc-port` discovery), 24 JUnit 5 unit/slice/WebFlux/in-process gRPC tests, Spring Boot Actuator probes/metrics, non-root multi-stage Dockerfiles, full-stack `compose.yaml`, `.env.example` + `application-prod.yml`, `qodana.yaml`, and baseline GitHub Actions CI (`.github/workflows/ci.yml`).
- **Current position in roadmap:** **Phase A, Phase B, and Step 3 (Distributed Redis Rate Limiting + Resilience4j in `api-gateway`) are complete (`39` unit/slice/gRPC tests + `5` Testcontainers PostgreSQL/Redis ITs passing). The next active phase is Phase C (CI standardized testing: Buf proto checks, Compose smoke tests, and Testcontainers/resilience CI gates) alongside Phase G (DevSecOps & JWT rotation).**
- **Strongest immediate priorities (active `PLAN.md`):**
  1. Complete **Phase C CI test & contract gates** (Testcontainers execution in GitHub Actions, Buf `.proto` breaking-change checks, and Compose end-to-end smoke tests).
  2. Harden **Phase G identity & CI security gates** (JWT key rotation with `kid`/multi-key verification, CORS/security headers & payload size caps, gRPC TLS outside local Compose, SAST via CodeQL/Qodana, Trivy, Gitleaks, Dependabot, and audit/policy checks).
- **Deferred / Future tracks (moved to [FUTURE_PLAN.md](FUTURE_PLAN.md)):** Full Observability stack (Prometheus/Grafana/OpenTelemetry/Loki — Phase F), Terraform IaC (Phase D), Continuous Delivery & rollback (Phase E), and Kubernetes Networking / Envoy & Istio Service Mesh (Phase H).

Do not jump to Kubernetes, Istio, or complex cloud topologies before rate limiting, Resilience4j, CI security gates, and integration/smoke tests are working reliably.

## 2. Actual repository architecture

```mermaid
flowchart LR
    Client[Client or web app] -->|HTTP/REST :8080| Gateway[api-gateway<br/>Spring Cloud Gateway WebFlux]
    Gateway -->|Eureka discovery grpc-port| Eureka[eureka-service<br/>Eureka Server :8761]
    Profile[profile-service<br/>HTTP :8081 / gRPC :9091] -->|register| Eureka
    Expense[expense-service<br/>HTTP :8082 / gRPC :9092] -->|register| Eureka
    Gateway -. Eureka client .-> Eureka
    Gateway -->|HTTP/2 gRPC| Profile
    Gateway -->|HTTP/2 gRPC| Expense
    Profile -->|JDBC + Flyway| ProfileDB[(PostgreSQL<br/>expense_tracker_profile_service)]
    Expense -->|JDBC + Flyway| ExpenseDB[(PostgreSQL<br/>expense_tracker_expense_service)]
    Contracts[grpc-contracts<br/>Protobuf and Java stubs] -. dependency .-> Profile
    Contracts -. dependency .-> Expense
    Contracts -. dependency .-> Gateway
```

### Deployment and communication state

| Element | Implemented state | Evidence |
|---|---|---|
| Parent Maven reactor | Multi-module parent POM (Java 21, Spring Boot `3.5.16`, Spring Cloud `2025.0.3`, Spring gRPC `0.11.0`, `jjwt 0.12.6`) | [`pom.xml`](../pom.xml) |
| Eureka server | Running Spring Eureka server on `:8761` with Actuator probes | [`eureka-service/pom.xml`](../eureka-service/pom.xml), [`application.yml`](../eureka-service/src/main/resources/application.yml) |
| Eureka clients | Configured across `profile-service`, `expense-service` (with `grpc-port` metadata), and `api-gateway` | [`profile-service/application.yml`](../profile-service/src/main/resources/application.yml), [`expense-service/application.yml`](../expense-service/src/main/resources/application.yml), [`api-gateway/application.yml`](../api-gateway/src/main/resources/application.yml) |
| API gateway | Full WebFlux REST-to-gRPC facade (`/api/v1/auth/*`, `/profiles/me`, `/categories`, `/transactions`, `/income`, `/balance`), JWT edge validation, `GrpcStubResolver` (5s deadline, round-robin) | [`SecurityConfig.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/config/SecurityConfig.java), [`GrpcStubResolver.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/grpc/GrpcStubResolver.java) |
| Profile REST & gRPC | `ProfileController` (`/api/v1/profiles`) and `ProfileGrpcService` (`Register`, `Login`, `GetProfile`), BCrypt, stateless JWT | [`ProfileController.java`](../profile-service/src/main/java/com/krrish/expensetracker/profile_service/controller/ProfileController.java), [`ProfileGrpcService.java`](../profile-service/src/main/java/com/krrish/expensetracker/profile_service/grpc/ProfileGrpcService.java) |
| Expense REST & gRPC | `Category`, `Transaction`, `Income`, `Balance` entities/repos (`JOIN FETCH`)/services, 4 REST controllers, 14 gRPC RPCs | [`ExpenseGrpcService.java`](../expense-service/src/main/java/com/krrish/expensetracker/expense_service/grpc/ExpenseGrpcService.java), [`expense-service/pom.xml`](../expense-service/pom.xml) |
| Shared contracts | 17 unary RPC definitions across 6 `.proto` files and generated Java stubs | [`expense.proto`](../grpc-contracts/src/main/proto/expense.proto), [`profile.proto`](../grpc-contracts/src/main/proto/profile.proto), [`crud/`](../grpc-contracts/src/main/proto/crud) |
| PostgreSQL & migrations | Compose `postgres:18-alpine` with per-service password-bearing owner roles + Flyway `V1` migrations + `ddl-auto: validate` | [`compose.yaml`](../compose.yaml), [`entrypoint.sh`](../entrypoint.sh), [`V1__init_profiles.sql`](../profile-service/src/main/resources/db/migration/V1__init_profiles.sql), [`V1__init_expense.sql`](../expense-service/src/main/resources/db/migration/V1__init_expense.sql) |
| Containers | Non-root multi-stage Dockerfiles (`eclipse-temurin:21-jre-alpine`, `appuser`) + `.dockerignore` + 5-container `compose.yaml` with readiness health checks | [`compose.yaml`](../compose.yaml), [`.dockerignore`](../.dockerignore), [`api-gateway/Dockerfile`](../api-gateway/Dockerfile) |
| CI/CD | Baseline GitHub Actions CI running `./mvnw -B clean verify` and building all 4 Docker images; no CD, SAST, Trivy, Gitleaks, or smoke test stage yet | [`.github/workflows/ci.yml`](../.github/workflows/ci.yml) |
| Static analysis | `qodana.yaml` (`jetbrains/qodana-jvm-community:2026.3`, JDK 21) present locally; not wired in CI; no SonarQube or CodeQL yet | [`qodana.yaml`](../qodana.yaml) |
| IaC | No Terraform or other infrastructure as code | Repository-wide inspection |
| Observability | Actuator `health` (liveness/readiness), `info`, `metrics`, and gRPC health enabled; no Prometheus, OpenTelemetry, JSON logs, Loki, or Alertmanager yet | Service `application.yml` files |
| Tests | 39 unit/slice/WebFlux/gRPC tests + 5 Testcontainers ITs (`Postgres` + `Redis`) | Module `src/test/` directories |
| Runtime resilience & edge security | 5s gRPC client deadline, graceful shutdown (`30s` + `45s` Compose grace), Redis distributed rate limiting (`429` + Lua Token Bucket), and Resilience4j (`CircuitBreaker`, `TimeLimiter`, `Retry`, `Bulkhead`) exist; **no** JWT rotation, gRPC TLS, CORS/header hardening, or audit event logging | Codebase inspection |

## 3. Module inventory

| Module | Type | Responsibility | Packaging | Key external dependencies |
|---|---|---|---|---|
| `expense-tracker-parent` | Reactor/POM library | Java 21 and dependency version management | `pom` | Spring Boot `3.5.16`, Spring Cloud `2025.0.3`, Spring gRPC `0.11.0`, `jjwt 0.12.6`, `springdoc 2.8.5` |
| `eureka-service` | Deployable service (`1.0.0-SNAPSHOT`) | Eureka registry | Executable JAR | Eureka Server, Actuator |
| `api-gateway` | Deployable service (`1.0.0-SNAPSHOT`) | Public HTTP entry point, JWT edge validation, REST-to-gRPC facade | Executable JAR | WebFlux gateway, Security, Validation, Actuator, Eureka client, JJWT, Springdoc WebFlux, `grpc-contracts`, Spring gRPC client, test starters |
| `profile-service` | Deployable service (`1.0.0-SNAPSHOT`) | User registration, login, profile lookup, JWT issuance | Executable JAR | Web, JPA, Security, Validation, Actuator, Flyway, PostgreSQL, JJWT, Eureka, Spring gRPC, Springdoc, test starters |
| `expense-service` | Deployable service (`1.0.0-SNAPSHOT`) | Categories, transactions, income, balance | Executable JAR | Web, JPA, Security, Validation, Actuator, Flyway, PostgreSQL, JJWT, Eureka, Spring gRPC, Springdoc, test starters |
| `grpc-contracts` | Shared library (`1.0.0-SNAPSHOT`) | Protobuf schemas and generated Java/gRPC code | JAR | `grpc-protobuf`, `grpc-stub`, `protobuf-java-util`, `protobuf-maven-plugin` |

The `grpc-contracts` module is a shared library. `eureka-service`, `api-gateway`, `profile-service`, and `expense-service` are deployables. The parent POM is not deployed as an application.

## 4. Current-state DevOps assessment

### Build and packaging

- Java 21 is standardized in the root POM (`<java.version>21</java.version>`) and Maven modules. (Note: hosts with system `JAVA_HOME` pointing to an older JDK must export `JAVA_HOME` to Java 21 when running `./mvnw`.)
- Maven Wrapper (`3.9.16`) is configured at the root and in modules.
- Root [`pom.xml`](../pom.xml) centralizes Spring Boot, Spring Cloud, Spring gRPC, JJWT, Springdoc, gRPC, and Protobuf versions.
- **Standardized build — done:** All modules inherit `1.0.0-SNAPSHOT` from [`pom.xml`](../pom.xml), `.mvn/maven.config` standardizes parallel batch/fail-at-end flags (`-T 1C`, `--no-transfer-progress`, `--fail-at-end`), `./mvnw clean verify` builds `grpc-contracts` and all 4 deployables consistently, and multi-stage `Dockerfile`s build runnable `eclipse-temurin:21-jre-alpine` images (`exec java` for direct `SIGTERM` delivery). *(Dockerfiles pass `-DskipTests` because CI runs `./mvnw -B clean verify` prior to image builds.)*
- `qodana.yaml` exists for local/IDE static analysis, but no Maven quality/audit plugin (Checkstyle, SpotBugs, OWASP Dependency-Check, CycloneDX SBOM) or CI SAST job is wired yet.

### Application and distributed systems

- `profile-service` exposes REST on `:8081` and gRPC on `:9091`.
- `expense-service` exposes REST on `:8082` and gRPC on `:9092` (14 unary RPCs).
- `api-gateway` exposes public HTTP on `:8080` and translates REST calls to gRPC via `GrpcStubResolver` (Eureka `grpc-port` discovery with round-robin selection and static fallback).
- `GrpcStubResolver` sets a 5-second gRPC deadline (`withDeadlineAfter(5, TimeUnit.SECONDS)`).
- Spring Boot Actuator (`/actuator/health/liveness`, `/actuator/health/readiness`, `/actuator/info`, `/actuator/metrics`) and Spring gRPC health checks are enabled.
- **Graceful shutdown & `SIGTERM`:** All 4 deployables use `exec java` in `Dockerfile` `ENTRYPOINT` (so the JVM runs as PID 1 and receives `SIGTERM`), configure `server.shutdown: graceful` with `spring.lifecycle.timeout-per-shutdown-phase: 30s`, and [`GrpcStubResolver.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/grpc/GrpcStubResolver.java) drains `ManagedChannel`s via `shutdown()` + `awaitTermination(5s)` before `shutdownNow()`.
- **Resilience & Rate Limiting — done:**
  - **Distributed Redis Rate Limiting:** [`token_bucket.lua`](../api-gateway/src/main/resources/scripts/token_bucket.lua), [`RedisTokenBucketRateLimiter.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/ratelimit/RedisTokenBucketRateLimiter.java), and [`GatewayRateLimitWebFilter.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/ratelimit/GatewayRateLimitWebFilter.java) (`RedisRateLimiter` + `ipKeyResolver` for `/api/v1/auth/**` and `userOrIpKeyResolver` for `/api/v1/**`, HTTP `429` + `Retry-After` + `X-RateLimit-*`).
  - **Resilience4j around gRPC:** [`GrpcResilienceExecutor.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/grpc/GrpcResilienceExecutor.java) wraps `profileService` and `expenseService` separately with `Bulkhead`, `TimeLimiter` (`5.5s`), `CircuitBreaker` (ignoring `4xx` gRPC codes via [`GrpcInfrastructureFailurePredicate.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/grpc/GrpcInfrastructureFailurePredicate.java)), and idempotent-read `Retry` ([`GrpcRetryableFailurePredicate.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/grpc/GrpcRetryableFailurePredicate.java)), mapped to `503`/`504` in [`GatewayExceptionHandler.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/exception/GatewayExceptionHandler.java).
- **Remaining network security:**
  - **Plaintext gRPC:** `api-gateway` uses `negotiation-type: plaintext`; gRPC TLS is not configured for deployed environments.

### Security

- Passwords are hashed with BCrypt (`BCryptPasswordEncoder`).
- Stateless JWT Bearer authentication is enforced at `api-gateway`, `profile-service`, and `expense-service`, requiring secrets `>= 32` bytes (`HS256`).
- Production fail-fast is enforced via `application-prod.yml` in `api-gateway`, `profile-service`, and `expense-service` (no fallback defaults for `JWT_SECRET`, `DB_USERNAME`, or `DB_PASSWORD`).
- `.env` is gitignored and `.env.example` provides a clean template; `entrypoint.sh` provisions least-privilege password-bearing DB owners (`profile_svc_user`, `expense_svc_user`) with `public` schema ownership.
- Gateway controllers derive `ownerEmail` from the authenticated JWT principal (`Authentication.getName()`) rather than trusting request body emails.
- **Remaining security gaps:**
  - **No JWT key rotation:** `JwtService` in all three services loads a single static symmetric secret (`app.jwt.secret`). There is no `kid` (key ID) header, dual/multi-key verification window, JWKS endpoint, or automated rotation support.
  - **No rate limiting against DoS:** `api-gateway` has no request rate limiter (e.g., Spring Cloud Gateway `RequestRateLimiter` with Redis or Bucket4j) and no explicit request payload/header size limits.
  - **Swagger/OpenAPI exposed in prod:** `/v3/api-docs/**`, `/swagger-ui/**`, and `/swagger-ui.html` are `permitAll()` in all three `SecurityConfig` classes with no profile restriction.
  - **Direct profile lookup lack of ownership check:** `GET /api/v1/profiles/{email}` on `profile-service` is authenticated-only without ownership enforcement (mitigated externally only when gateway routes only `/api/v1/profiles/me`, not if `profile-service` is directly reachable).
  - **No CORS allowlist or security headers** (CSP, HSTS, X-Frame-Options, etc.) explicitly configured at `api-gateway`.
  - **No SAST, Trivy, secret scanning, dependency/license policy, or audit checks in CI:** `CodeQL`, `SonarQube`, `Qodana` CI step, `Trivy` (image/filesystem/dependency scanning), `Gitleaks`, `Dependabot`, `SECURITY.md`, SBOM/Cosign signing, and audit event logging are absent.

### Database and startup readiness

- Compose (`postgres:18-alpine`) initializes two isolated databases with dedicated password-bearing owners via `entrypoint.sh`.
- Both `profile-service` and `expense-service` run **Flyway** (`V1__init_profiles.sql`, `V1__init_expense.sql`) with `spring.jpa.hibernate.ddl-auto: validate`.
- Compose enforces startup readiness via `healthcheck` (`/actuator/health/readiness`) and `depends_on: condition: service_healthy` across all 5 containers.
- **Still missing:** CI integration tests verifying Flyway + JPA against real PostgreSQL (Testcontainers), plus database backup, restore, retention, and disaster-recovery procedures.

### Operational readiness

- Actuator health probes (`liveness`, `readiness`), `info`, and `metrics` are exposed across all 4 services.
- **Still missing:**
  - Prometheus registry/scrape endpoint (`micrometer-registry-prometheus`), Grafana dashboards, Alertmanager rules.
  - Structured JSON logging, correlation/request IDs, and OpenTelemetry trace propagation across WebFlux -> gRPC -> JPA.
  - CI smoke tests against the Compose stack, release tagging, deployment promotion, and rollback automation.

## 5. Architecture and deployment diagrams

### Current module dependencies

```mermaid
flowchart TB
    Root[expense-tracker-parent] --> Eureka[eureka-service]
    Root --> Gateway[api-gateway]
    Root --> Profile[profile-service]
    Root --> Expense[expense-service]
    Root --> Contracts[grpc-contracts]
    Gateway -.-> Contracts
    Profile -.-> Contracts
    Expense -.-> Contracts
```

### Current local Docker Compose topology

```mermaid
flowchart LR
    Dev[Developer] --> Compose[Docker Compose]
    Compose --> Eureka[eureka-service :8761]
    Compose --> Profile[profile-service :8081/:9091]
    Compose --> Expense[expense-service :8082/:9092]
    Compose --> Gateway[api-gateway :8080]
    Compose --> PG[(postgres-db :5432<br/>pg_data volume)]
    Gateway --> Eureka
    Profile --> Eureka
    Expense --> Eureka
    Gateway -->|HTTP/2 plaintext gRPC| Profile
    Gateway -->|HTTP/2 plaintext gRPC| Expense
    Profile --> PG
    Expense --> PG
```

### Recommended small-cloud deployment

```mermaid
flowchart LR
    Client[Client] -->|TLS HTTPS| LB[Load balancer]
    LB --> Gateway[api-gateway instances]
    Gateway -->|private network / HTTP-2 TLS| Profile[profile-service instances]
    Gateway -->|private network / HTTP-2 TLS| Expense[expense-service instances]
    Profile --> DB[(Managed or separate PostgreSQL)]
    Expense --> DB
    Gateway --> Secrets[Secrets manager]
    Profile --> Secrets
    Expense --> Secrets
    Gateway --> Monitoring[Metrics, traces, and logs]
    Profile --> Monitoring
    Expense --> Monitoring
```

Eureka remains useful for local/Compose and VM-based deployments, but platform-native DNS/Services should replace or bypass Eureka in Kubernetes.

## 6. Identified gaps and risks

| Priority | Status | Finding | Evidence | Operational impact | Recommendation |
|---|---|---|---|---|---|
| P0 | **Resolved** | Service feature implementation | [`ProfileGrpcService.java`](../profile-service/src/main/java/com/krrish/expensetracker/profile_service/grpc/ProfileGrpcService.java), [`ExpenseGrpcService.java`](../expense-service/src/main/java/com/krrish/expensetracker/expense_service/grpc/ExpenseGrpcService.java), [`AuthController.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/controller/AuthController.java) | Full end-to-end REST -> gRPC -> Postgres flow works | Maintain parity as hardening changes are added |
| P0 | **Resolved** | Production secret defaults & DB isolation | `application-prod.yml`, [`.env.example`](../.env.example), [`entrypoint.sh`](../entrypoint.sh) | Prod fails fast without secrets; separate DB owners | Keep secrets injected from secret stores in cloud |
| P0 | **Resolved** | Database migrations & readiness probes | Flyway `V1` SQLs, `ddl-auto: validate`, Actuator probes | Schema drift prevented; Compose readiness gated | Add Testcontainers migration verification in CI |
| P0 | **Resolved** | Containerization & baseline CI | 4 non-root `Dockerfile`s, [`compose.yaml`](../compose.yaml), [`.github/workflows/ci.yml`](../.github/workflows/ci.yml) | Builds and packages consistently | Expand CI with tests, scans, and smoke checks |
| P0 | **Partial** | Gateway rate limiting implemented; body/header size caps remaining | [`GatewayRateLimitWebFilter.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/ratelimit/GatewayRateLimitWebFilter.java), [`token_bucket.lua`](../api-gateway/src/main/resources/scripts/token_bucket.lua) | Distributed Redis per-IP/per-user `429` limits active; explicit payload/header caps still missing | Add WebFlux max request body/header size limits |
| P0 | **Open** | No JWT signing key rotation | `JwtService` in gateway, profile, and expense | Compromised key or key rollover invalidates all active tokens with no grace window | Add `kid` header + dual/multi-key verification list (or asymmetric JWKS) |
| P0 | **Resolved** | Swagger/OpenAPI restricted in `prod` | `application-prod.yml` & `SecurityConfig` in all 3 HTTP services | `/swagger-ui/**` & `/v3/api-docs/**` disabled and non-public when `springdoc.swagger-ui.enabled=false` | Keep disabled in `prod` |
| P0 | **Open** | No SAST, Trivy, or secret scanning in CI | [`.github/workflows/ci.yml`](../.github/workflows/ci.yml) (`qodana.yaml` exists only locally) | Vulnerable dependencies, container CVEs, code flaws, or leaked secrets can merge | Add Trivy (image + fs + deps), Gitleaks, CodeQL/SonarQube/Qodana, Dependabot |
| P1 | **Resolved** | Resilience4j circuit breaker, timeout, retry & bulkhead | [`GrpcResilienceExecutor.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/grpc/GrpcResilienceExecutor.java), [`GatewayExceptionHandler.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/exception/GatewayExceptionHandler.java) | Isolates `expenseService` vs `profileService`, prevents cascading stalls, maps `503`/`504` | Tune thresholds with production traffic |
| P1 | **Partial** | Standardized test gaps (39 unit/slice + 5 Testcontainers ITs done; Buf/Compose smoke missing) | `RateLimiterTest`, `GrpcResilienceExecutorTest`, `RedisRateLimiterIT`, `ProfileRepositoryIT`, `ExpenseRepositoryIT` | Proto breaking changes or broken Compose CI wiring could still slip into `main` | Wire Buf breaking check and CI Compose smoke tests in Phase C |
| P1 | **Resolved** | Standardized build & graceful shutdown | All modules `1.0.0-SNAPSHOT`, `.mvn/maven.config`, `@sha256` pinned Dockerfiles (`exec java`), `server.shutdown: graceful`, `stop_grace_period: 45s` | Reproducible reactor build and clean `SIGTERM` request draining | Maintain as integration/security steps are added |
| P1 | **Partial** | Plaintext internal gRPC (`GET /profiles/{email}` ownership fixed) | [`api-gateway/application.yml`](../api-gateway/src/main/resources/application.yml), [`ProfileController.java`](../profile-service/src/main/java/com/krrish/expensetracker/profile_service/controller/ProfileController.java) | Ownership check now enforces `403` on `/profiles/{email}`; internal gRPC remains plaintext | Enable gRPC TLS outside local dev |
| P1 | **Open** | Missing audit checks, security policies, and CORS/headers | Repo-wide inspection | No security event audit trail, license/vuln policy, or `SECURITY.md` | Add security/audit logging, dependency/license gate, CORS & security headers, `SECURITY.md` |
| P1 | **Open** | Observability limited to Actuator probes & basic metrics | `application.yml` files | No distributed traces, Prometheus scrape, JSON correlation logs, or alerts | Add `micrometer-registry-prometheus`, OpenTelemetry, JSON logs + trace IDs, Grafana/Loki |
| P2 | **Open** | No SBOM, image signing/provenance, or artifact publishing | [`.github/workflows/ci.yml`](../.github/workflows/ci.yml) | Software supply chain not verifiable | Generate CycloneDX/Syft SBOM, provenance, and Cosign signatures on release images |
| P2 | **Open** | No backup/restore or CD/rollback pipeline | [`compose.yaml`](../compose.yaml) | Data loss risk and manual deployments | Add tested DB backup/restore runbook and CD promotion/rollback |
| P3 | **Future** | Observability stack, Terraform IaC, CD, and Kubernetes/Istio | Repo-wide inspection | Deferred until active rate limiting, Resilience4j, CI, and DevSecOps gates pass | Tracked in [FUTURE_PLAN.md](FUTURE_PLAN.md) |

## 7. Recommended target architecture

The target for this project is a small, independently deployable microservices platform:

- Public HTTPS terminates at a cloud load balancer or gateway.
- `api-gateway` validates JWTs (with key-rotation support), enforces route-level authorization, **DoS rate limiting**, request size limits, security headers, **Resilience4j circuit breakers**, and error mapping.
- `profile-service` remains the authentication and profile authority.
- `expense-service` owns expense categories, transactions, and income/balance data.
- Profile and expense use separate PostgreSQL databases and Flyway migrations.
- All deployables implement **graceful shutdown** (`server.shutdown: graceful` + orderly gRPC channel/server drain).
- gRPC remains internal over HTTP/2 (plaintext for local Compose, TLS/mTLS in deployed environments).
- OpenTelemetry produces traces and metrics; Prometheus/Grafana provide JVM and application metrics, Loki provides structured JSON logs, and alerts route through Alertmanager.

## 8. Technology choices and alternatives

| Choice | Recommended use | Alternative | Decision |
|---|---|---|---|
| Maven Wrapper | Required now | System Maven or Gradle | Retained; add `.mvn/maven.config` and align versions |
| Docker & Compose | Local parity and single-host stack | Native JARs | Implemented with multi-stage non-root images |
| GitHub Actions | Required CI/CD | Jenkins or GitLab CI | Adopted in `.github/workflows/ci.yml` |
| Flyway | Required database migrations | Liquibase | Implemented per domain service (`V1`) |
| PostgreSQL | Required by current architecture | Managed RDS in cloud | Retained; one database + owner per service |
| Eureka | Local/VM discovery | Kubernetes DNS or Consul | Retained locally; reassess in Kubernetes |
| Spring Cloud Gateway | Public HTTP entry point | nginx or Traefik alone | Implemented; add rate limiting & circuit breaker |
| Resilience4j | Circuit breakers, retries, bulkheads | Custom fallback code | Adopt at `api-gateway` around gRPC stubs |
| Spring gRPC | Internal service contracts | REST or raw gRPC | Implemented; add Buf breaking check & TLS in prod |
| Qodana + CodeQL / SonarQube | SAST & code quality | Semgrep alone | `qodana.yaml` present; wire Qodana + CodeQL (or SonarQube) in CI |
| Trivy | Primary container, secondary fs/repo & dependency CVE/misconfig scan | Grype / OWASP Dependency-Check | Adopt Trivy in CI as primary scanner (plus Dependabot) |
| Gitleaks | Secret detection | TruffleHog | Adopt Gitleaks in CI + pre-commit |
| OpenTelemetry + Prometheus/Grafana | Tracing, metrics, dashboards | Micrometer-only | Basic Actuator `/actuator/metrics` active now; full stack deferred to [FUTURE_PLAN.md](FUTURE_PLAN.md) |
| Terraform | Cloud IaC | Pulumi / manual setup | Deferred to [FUTURE_PLAN.md](FUTURE_PLAN.md) (Phase D) |
| Kubernetes + Helm + Argo CD / Istio | Future orchestration, networking & mesh | ECS / Docker Compose VM | Deferred to [FUTURE_PLAN.md](FUTURE_PLAN.md) (Phase H) after scale/operations need |

## 9. Complete phased roadmap

### Phase A — Development and build standardization (`Done — 100%`)

**Priority:** P0/P1. **Remaining effort:** 0h (next up: Step 3 Rate Limiting & Resilience4j below).

Completed:

- [x] Java 21 standardized across root and module POMs; Maven Wrapper (`3.9.16`) verified.
- [x] Module versions unified to `1.0.0-SNAPSHOT`, `<name>api-gateway</name>` set, and `.mvn/maven.config` added.
- [x] **Graceful shutdown** configured (`server.shutdown: graceful`, `spring.lifecycle.timeout-per-shutdown-phase: 30s`, and orderly `ManagedChannel.shutdown()`/`awaitTermination` in `GrpcStubResolver`).
- [x] Root POM centralizes BOMs (`spring-cloud-dependencies`, `spring-grpc-dependencies`, `jjwt`, `springdoc`).
- [x] Unit, slice, WebFlux, and in-process gRPC tests added (`27` JUnit 5 tests across 3 services, including `ProfileControllerTest`).
- [x] Testcontainers PostgreSQL 18 integration tests added (`ProfileRepositoryIT`, `ExpenseRepositoryIT` via `maven-failsafe-plugin`, passing `./mvnw -B verify`).
- [x] Flyway dependencies and `V1` migrations added; `hibernate.ddl-auto` set to `validate`.
- [x] Environment variables externalized with `application-prod.yml` failing fast when secrets are absent.
- [x] Ownership check enforced on `GET /api/v1/profiles/{email}` (`403 Forbidden`) and Swagger/OpenAPI disabled & non-public in `prod`.
- [x] Local startup, ports, Flyway, and E2E walkthrough documented (`README.md`, `docs/*`).

### Phase B — Containerization (`Done — 100%`)

**Priority:** P0. **Remaining effort:** 0h.

Completed:

- [x] Multi-stage Dockerfiles (`maven:3.9-eclipse-temurin-21` -> `eclipse-temurin:21-jre-alpine`) for all 4 deployables with `exec java` `ENTRYPOINT` for direct `SIGTERM` delivery and `@sha256` pinned base image digests.
- [x] Non-root container user (`appuser:appgroup`) and container JVM ergonomics (`-XX:MaxRAMPercentage=75.0`).
- [x] Actuator readiness/liveness health endpoints and Docker Compose health checks (`service_healthy`).
- [x] Full-stack `compose.yaml` (Postgres + Redis + Eureka + Profile + Expense + Gateway) with named `pg_data` volume and `stop_grace_period: 45s` on all 4 Java services.
- [x] `.dockerignore` excluding `.git`, `.env*`, `target/`, IDE/docs files.

### Active Execution Plan (Step 3: Apply Rate Limiting & Resilience4j in Project)

**Context from codebase inspection:** `api-gateway` currently has **no** Redis dependency, **no** rate limiter (`RequestRateLimiter` / Bucket4j), and **no** Resilience4j dependency or wrappers. All endpoints (`/api/v1/auth/**`, `/api/v1/profiles/me`, `/api/v1/categories/**`, `/api/v1/transactions/**`, `/api/v1/income/**`, `/api/v1/balance/**`) are implemented as WebFlux `@RestController`s calling [`GatewayMapper.callGrpc`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/service/GatewayMapper.java#L35-L37) -> [`GrpcStubResolver`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/grpc/GrpcStubResolver.java) (`5s` gRPC deadline, `Schedulers.boundedElastic()`).

#### Stage 1 — Core Algorithms in Plain Java (Counters, Refill, Time & Concurrency)
- [x] Implement standalone plain-Java prototypes + JUnit 5 concurrency tests (`ExecutorService` + `CountDownLatch`) in `api-gateway` (`RateLimiter`, `FixedWindowRateLimiter`, `TokenBucketRateLimiter`, `RateLimiterTest`):
  - **Fixed Window Counter:** Map/slot keyed by `windowId = Math.floorDiv(nanoClock, windowDurationNanos)` with atomic `ConcurrentHashMap.compute` rollover/increment, demonstrating boundary burst behavior.
  - **Token Bucket:** `capacity`, `refillTokensPerSecond`, `double tokens` + `lastRefillNanos` using monotonic `System.nanoTime()`, fractional refill clamping to `capacity`, and per-key `synchronized (bucket)`.
- [x] Verify thread safety, zero negative token drift, and deterministic behavior with an injectable time source (`LongSupplier nanoClock`) before moving to Redis.

#### Stage 2 — Distributed Redis Rate Limiting (TTL, INCR, ZSET, Lua & Atomic State)
- [x] Added `spring-boot-starter-data-redis-reactive` (managed by Spring Boot `3.5.16`) to [`api-gateway/pom.xml`](../api-gateway/pom.xml) and `redis:7-alpine` to [`compose.yaml`](../compose.yaml).
- [x] Implemented optimal atomic single-Hash Token Bucket Lua script ([`token_bucket.lua`](../api-gateway/src/main/resources/scripts/token_bucket.lua)) + [`RedisTokenBucketRateLimiter.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/ratelimit/RedisTokenBucketRateLimiter.java) using Redis `TIME`, `HMGET`, `HSET`, `PEXPIRE`, and per-IP (`rl:auth:ip:<ip>`) / per-user (`rl:api:user:<email>`) namespaces.

#### Stage 3 — Integrate Spring Cloud Gateway (`RequestRateLimiter`, `KeyResolver`, `429` & Multi-Instance Test)
- [x] Configured Spring Cloud Gateway `RedisRateLimiter` per-route policies (`auth-route`, `api-route`) and custom `KeyResolver` beans (`ipKeyResolver`, `userOrIpKeyResolver`) in [`GatewayRateLimitConfig.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/ratelimit/GatewayRateLimitConfig.java).
- [x] Wired [`GatewayRateLimitWebFilter.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/ratelimit/GatewayRateLimitWebFilter.java) in [`SecurityConfig.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/config/SecurityConfig.java) after authorization, returning `429 Too Many Requests` + `Retry-After` + `X-RateLimit-*` + JSON `ApiError`.
- [x] Verified multi-instance shared state against `redis:7-alpine` in [`RedisRateLimiterIT.java`](../api-gateway/src/test/java/com/krrish/expensetracker/api_gateway/ratelimit/RedisRateLimiterIT.java).

#### Stage 4 — Resilience4j Around gRPC (`CircuitBreaker`, `TimeLimiter`, `Retry`, `Bulkhead`)
- [x] Added `spring-cloud-starter-circuitbreaker-reactor-resilience4j`, `resilience4j-retry`, `resilience4j-bulkhead`, `resilience4j-reactor`, and `resilience4j-micrometer` to [`api-gateway/pom.xml`](../api-gateway/pom.xml).
- [x] Wrapped `profileService` and `expenseService` gRPC calls in [`GrpcResilienceExecutor.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/grpc/GrpcResilienceExecutor.java) + [`GatewayMapper.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/service/GatewayMapper.java) with separate CircuitBreaker, TimeLimiter (`5.5s`), idempotent-read-only Retry, and Bulkhead policies ignoring `4xx` gRPC errors.
- [x] Mapped `CallNotPermittedException` (`503`), `BulkheadFullException` (`503`), and `TimeoutException` (`504`) in [`GatewayExceptionHandler.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/exception/GatewayExceptionHandler.java) and verified state transitions (`CLOSED -> OPEN -> HALF_OPEN -> CLOSED`) + isolation in [`GrpcResilienceExecutorTest.java`](../api-gateway/src/test/java/com/krrish/expensetracker/api_gateway/grpc/GrpcResilienceExecutorTest.java) and [`GatewayWebFluxTest.java`](../api-gateway/src/test/java/com/krrish/expensetracker/api_gateway/controller/GatewayWebFluxTest.java).

### Phase C — CI & Standardized Testing (`In Progress — ~75%`)

**Priority:** P0/P1. **Remaining effort:** 3–5 engineering hours.

Completed:

- [x] GitHub Actions workflow ([`.github/workflows/ci.yml`](../.github/workflows/ci.yml)) on `push`/`pull_request` to `main` with Java 21 + Maven cache.
- [x] Separated **Unit & Slice tests** (`./mvnw -B test` — 39 tests) and **Testcontainers Integration tests** (`./mvnw -B verify` — 5 `*IT.java` tests against PostgreSQL 18 & Redis 7) with Surefire/Failsafe XML report artifacts uploaded (`actions/upload-artifact@v4`).
- [x] **Contract compatibility check:** [`buf.yaml`](../buf.yaml) (`WIRE_JSON` breaking rules on `grpc-contracts/src/main/proto`) wired into `proto-contract-check` CI job via `buf breaking`.
- [x] **End-to-end Compose smoke test:** [`scripts/compose-smoke-test.sh`](../scripts/compose-smoke-test.sh) boots [`compose.yaml`](../compose.yaml), verifies readiness, exercises register -> profile -> category -> income -> transaction -> balance (`749.50`) + `429` burst rate limiting, and is wired into `compose-smoke-test` CI job.

Remaining:

- [ ] Verify green remote GitHub Actions run across all 3 Phase C jobs (`unit-and-integration-tests`, `proto-contract-check`, `compose-smoke-test`).
- [ ] Add **CI security & audit gates** (SAST, Trivy primary/secondary/deps/container scanning, Gitleaks secret detection, Dependabot — detailed in Phase G).
- [ ] Publish SBOM/provenance artifacts and configure branch protection requiring CI checks on `main`.

### Deferred / Future Phases (Moved to [`FUTURE_PLAN.md`](FUTURE_PLAN.md))

Phases **D (Terraform IaC)**, **E (Continuous Delivery & Rollback)**, **F (Full Observability Stack — Prometheus, Grafana, OpenTelemetry, Loki)**, and **H (Kubernetes Networking, Envoy & Istio Service Mesh)** have been moved to [FUTURE_PLAN.md](FUTURE_PLAN.md) so this roadmap stays focused on immediate application resilience, testing, and DevSecOps gates.

*(Note: Basic Spring Boot Actuator `/actuator/health/liveness`, `/actuator/health/readiness`, `/actuator/info`, `/actuator/metrics`, and gRPC health checks are already enabled across all 4 services.)*

### Phase G — DevSecOps, Resilience & Audit Policies (`Started — ~15%`)

**Priority:** P0/P1. **Remaining effort:** 16–26 engineering hours. **Must/Should have**

Completed:

- [x] `application-prod.yml` (no JWT/DB secret fallbacks), `.env.example`, least-privilege DB owners (`entrypoint.sh`), BCrypt password hashing, non-root Dockerfiles.
- [x] **Graceful shutdown & `SIGTERM`:** `exec java` `ENTRYPOINT`, `server.shutdown: graceful`, `timeout-per-shutdown-phase: 30s`, and orderly gRPC channel drain in `GrpcStubResolver`.
- [x] Local Qodana config (`qodana.yaml` targeting `jetbrains/qodana-jvm-community:2026.3`, JDK 21).

Remaining:

- [ ] **JWT key rotation:** Support `kid` header + list of active/previous verification keys in `JwtProperties`/`JwtService` (or asymmetric RS256/EdDSA with JWKS) so keys rotate cleanly with zero downtime.
- [x] **Rate limiting against DoS:** `api-gateway` rate limiting implemented (`RedisRateLimiter` + custom `token_bucket.lua`, per-IP `/api/v1/auth/**` & per-user `/api/v1/**`); request body/header size caps remaining.
- [x] **Circuit breaker & bulkhead:** Resilience4j (`CircuitBreaker`, `TimeLimiter`, `Retry`, `Bulkhead`) integrated in `api-gateway` around `profileService` and `expenseService` gRPC calls with `503`/`504` mapping.
- [ ] **SAST:** Wire **CodeQL** (`.github/workflows/codeql.yml`) and **Qodana** / **SonarQube** in CI with quality gates.
- [ ] **Trivy (Primary, Secondary & Dependencies):**
  - *Primary:* Trivy container image scan on all 4 built images (block `CRITICAL`/`HIGH` unfixed/fixable CVEs per policy).
  - *Secondary:* Trivy filesystem/repo scan (`trivy fs` / misconfiguration scan on `Dockerfile`s, `compose.yaml`, future Terraform).
  - *Dependencies:* Trivy dependency/SBOM vulnerability scan (`pom.xml` / CycloneDX SBOM) + **Dependabot** automated dependency PRs.
- [ ] **Secret detection:** Add **Gitleaks** in GitHub Actions (scanning commit diffs/history) and optional local pre-commit hook.
- [ ] **Config & policies:** Add `SECURITY.md`, branch protection rules, CORS allowlist + security headers at `api-gateway`, restrict Swagger UI in `prod`, enforce gRPC TLS outside local Compose, and define vulnerability severity SLA & exception policy.
- [ ] **Audit checks:** Enable dependency/license audit checks in CI, add Spring Data JPA / security audit logging (auth failures, token errors, mutations with actor & timestamp without sensitive payloads), and audit exposed Actuator/Swagger endpoints.

*(Future orchestration, Kubernetes Networking, Envoy/Istio Service Mesh, Terraform IaC, CD, and full Prometheus/Grafana observability tracks live in [`FUTURE_PLAN.md`](FUTURE_PLAN.md).)*

## 10. Prioritized task breakdown (Current & Remaining)

| ID | Task | Status | Class | Priority | Remaining Effort | Depends on |
|---|---|---|---|---|---|---|
| 1 | Implement `profile-service`, `expense-service`, `api-gateway`, and 24 unit/slice/gRPC tests | **Done** | Must | P0 | 0h | — |
| 2 | Add Flyway migrations, Actuator probes, `application-prod.yml`, Dockerfiles, Compose, baseline CI | **Done** | Must | P0 | 0h | 1 |
| 3 | Standardize POM versions (`1.0.0-SNAPSHOT`), `<name>`, `.mvn/maven.config`, `exec java` entrypoint, and **graceful shutdown** | **Done** | Must | P0 | 0h | 2 |
| 4 | Harden `api-gateway`: **Plain-Java -> Redis -> Gateway Rate Limiting** & **Resilience4j** (Circuit Breaker, Timeout, Retry, Bulkhead) | **Done** | Must | P0 | 0h | 3 |
| 5 | Finish Phase A/B polish: Testcontainers Postgres tests, `/profiles/{email}` ownership, Swagger prod lock-down, Compose `stop_grace_period` & Redis, Dockerfile `@sha256` digests | **Done** | Must | P0 | 0h | 2, 3 |
| 6 | Implement **JWT key rotation** (`kid` + multi-key verification) | **Remaining** | Must | P0 | 4–6h | 1 |
| 7 | Add **standardized tests** in CI: Buf proto checks, Compose smoke tests, multi-instance rate-limit & Resilience4j chaos tests | **Partial** | Must | P0 | 6–8h | 4, 5 |
| 8 | Add **DevSecOps CI gates**: **Trivy** (container/fs/deps), **SAST** (CodeQL / SonarQube / Qodana), **Gitleaks**, Dependabot, **audit & license checks**, `SECURITY.md` | **Partial** | Must | P0/P1 | 6–10h | 2, 7 |
| 9 | Add gRPC TLS outside local Compose and security/JPA audit logging | **Remaining** | Should | P1 | 4–8h | 4, 6 |
| 10+ | **Future tracks** (Observability Prometheus/Grafana/OTel, Terraform IaC, CD/Rollback, Kubernetes Networking & Envoy/Istio) | **Deferred** | Should/Future | P1–P3 | See `FUTURE_PLAN.md` | 4–9 |

## 11. Active dependencies and sequencing

```mermaid
flowchart LR
    Done[Phases 1-6 Done:<br/>Services, Flyway, Docker, Basic CI] --> BuildStd[Build Cleanup &<br/>Graceful Shutdown]
    BuildStd --> Step3RL[Step 3: Plain Java -> Redis -><br/>Gateway RequestRateLimiter]
    BuildStd --> Step3R4J[Step 3: Resilience4j<br/>CB, Timeout, Retry, Bulkhead]
    Step3RL --> SecurityGates[JWT Rotation, Trivy,<br/>SAST, Gitleaks, Audits]
    Step3R4J --> SecurityGates
    Done --> Tests[Testcontainers, Buf,<br/>Compose Smoke & Chaos Tests]
    Tests --> SecurityGates
    SecurityGates --> FuturePlan[FUTURE_PLAN.md:<br/>Prometheus/Grafana -> Terraform -><br/>CD -> K8s Networking & Istio]
```

## 12. Estimated remaining effort and timeline (Active Scope)

Assuming focused work of ~8–12 engineering hours per week:

| Stage | Remaining active effort | Suggested calendar time |
|---|---:|---|
| Step 3: Rate limiting (Java -> Redis -> Gateway) + Resilience4j | 0h (**Done**) | Completed |
| JWT rotation + Standardized integration/contract/smoke tests + CI DevSecOps gates | 16–24h | 2–2.5 weeks |
| gRPC TLS & security/JPA audit logging | 4–8h | 0.5–1 week |
| Deferred tracks (Observability, Terraform IaC, CD, K8s Networking, Envoy/Istio) | See [`FUTURE_PLAN.md`](FUTURE_PLAN.md) | After active scope |

## 13. Learning objectives

### Build and application engineering

- Understand Maven parent POM, BOM, reactor, and wrapper behavior.
- Understand executable JARs, reproducible builds, and shared contract JAR publication.
- Understand database migration compatibility and `ddl-auto: validate` guarantees.

### Containers, resilience, and local operations

- Understand OCI images, layer caching, health checks, `SIGTERM` propagation, and non-root execution.
- Understand graceful shutdown, DoS rate limiting, and Resilience4j circuit breakers/bulkheads.
- Understand Compose networking, startup order, volumes, and secret injection.

### CI/CD and DevSecOps

- Understand pull request gates, SAST (CodeQL/SonarQube/Qodana), Trivy container/filesystem/dependency scanning, and Gitleaks secret detection.
- Understand JWT key rotation (`kid`, overlap windows), audit logging, SBOMs, and supply-chain provenance.

### gRPC, discovery, and observability

- Understand HTTP/2, unary RPC semantics, deadlines, cancellation, TLS trust, and retry safety.
- Understand RED/USE metrics, OpenTelemetry distributed trace propagation, and structured JSON correlation logs.

## 14. Acceptance criteria

- [x] Every deployable has a reproducible build and explicit Java 21 runtime.
- [x] No hard-coded production secret or database password remains (`application-prod.yml`).
- [x] Profile, expense, and gateway behavior has unit/slice/WebFlux/gRPC test coverage (39 tests) + Testcontainers Postgres/Redis integration tests (5 ITs).
- [x] Each deployable has Actuator liveness/readiness and metrics; domain services expose gRPC health.
- [x] Compose has named, health-checked services and persistent database volumes.
- [x] Database migrations are versioned with Flyway and validated by Hibernate.
- [x] All module versions and POM metadata are unified (`1.0.0-SNAPSHOT`), and graceful shutdown is configured.
- [ ] `.proto` compatibility (Buf) and CI Compose smoke tests pass in GitHub Actions.
- [ ] GitHub Actions enforces SAST (CodeQL/SonarQube/Qodana), Trivy (image/fs/deps), Gitleaks, and audit gates.
- [x] API gateway enforces DoS rate limiting (`429`) and Resilience4j circuit breakers/timeouts/retries/bulkheads, and prod Swagger is locked down (CORS/security headers & body size caps remaining).
- [ ] JWT signing supports zero-downtime key rotation.
- [ ] Public traffic uses TLS; internal gRPC uses HTTP/2 and TLS outside local development.
- *(Post-roadmap observability, CD rollback, and Kubernetes/Istio acceptance criteria live in [`FUTURE_PLAN.md`](FUTURE_PLAN.md).)*

## 15. Testing and validation strategy

| Test level | Current state | Scope | Tools |
|---|---|---|---|
| **Unit** | **Done** (included in 39 tests) | JWT, password, profile, domain, validation, `BigDecimal` math, mappers, plain-Java rate limiters, Resilience4j operators | JUnit 5, Mockito, AssertJ, StepVerifier |
| **Slice / WebFlux / WebMvc** | **Done** (`GatewayWebFluxTest`, `ProfileControllerTest`) | Gateway routing, JWT filter, exception mapping, ownership `403`, Swagger prod lock-down, circuit-open `503` | Spring Boot `WebTestClient`, `MockMvc` |
| **gRPC In-Process** | **Done** (`ProfileGrpcServiceTest`, `ExpenseGrpcServiceTest`) | Server RPCs and gRPC exception interceptor | `grpc-inprocess`, Spring gRPC |
| **Integration** | **Done locally** (`ProfileRepositoryIT`, `ExpenseRepositoryIT`, `RedisRateLimiterIT`; wire CI gate in Phase C) | Real PostgreSQL + Flyway migrations + JPA queries; Real Redis 7 Lua + multi-instance `429` | Testcontainers (`postgres:18-alpine`, `redis:7-alpine`) + Failsafe (`*IT.java`) |
| **Contract** | **Remaining** | `.proto` breaking-change checks | `buf breaking` in CI |
| **Smoke** | **Remaining** | End-to-end Compose boot, health probes, register/login/category/tx/balance | Docker Compose + curl/HTTP/gRPC script in CI |
| **Resilience** | **Done locally** (`GrpcResilienceExecutorTest`, `GatewayWebFluxTest`, `RedisRateLimiterIT`; CI chaos/smoke in Phase C) | Circuit breaker trip/recovery, TimeLimiter, Retry, Bulkhead, rate-limit `429` | `WebTestClient`, `StepVerifier`, Testcontainers |
| **Container & Security** | **Remaining** | Non-root, CVE scan, SAST, secret scan, license audit | Trivy, CodeQL/SonarQube/Qodana, Gitleaks |

## 16. Security & resilience checklist

- [x] Remove fallback JWT and database credentials from production (`application-prod.yml`).
- [x] Use separate database users with least-privilege ownership (`entrypoint.sh`).
- [x] Store passwords with BCrypt.
- [x] Run containers as non-root (`appuser` in Alpine JRE 21).
- [ ] **Rotate JWT signing keys** (`kid` + multi-key verification / secret manager).
- [x] **Add gateway rate limiting** (anti-DoS / brute-force protection; request size limits remaining).
- [x] **Add Resilience4j circuit breakers** across gateway gRPC calls.
- [x] Add ownership check to `GET /api/v1/profiles/{email}` (strong password policy remaining).
- [x] Protect/disable Swagger UI and `/v3/api-docs` outside development.
- [ ] Enforce security headers and CORS allowlists at `api-gateway`.
- [ ] Use TLS for public HTTPS and deployed internal gRPC.
- [ ] Wire **SAST** (CodeQL and SonarQube/Qodana) in GitHub Actions.
- [ ] Wire **Trivy** (primary container image scan, secondary repo/IaC misconfig scan, dependency CVE scan) and **Dependabot**.
- [ ] Wire **Gitleaks** secret detection, SBOM/provenance generation, and **audit checks** (security/JPA audit logs + CI dependency/license policy).
- [ ] Add `SECURITY.md`, branch protection rules, and vulnerability severity/exception policy.
- [ ] Use GitHub OIDC instead of stored cloud keys when cloud deployment begins.

## 17. Observability baseline (Active vs. Future)

- **Active now:** Spring Boot Actuator liveness/readiness (`/actuator/health/liveness`, `/actuator/health/readiness`), `/actuator/info`, `/actuator/metrics` (including Resilience4j & gateway metrics once wired), and gRPC health checks.
- **Deferred to [`FUTURE_PLAN.md`](FUTURE_PLAN.md):** Prometheus scrape (`/actuator/prometheus`), Grafana dashboards (monitoring rejected `429` requests, circuit breaker states, latency, and downstream failures), structured JSON logs, Loki, Alertmanager, and OpenTelemetry trace propagation.

## 18. Deployment and rollback strategy

1. Build immutable JAR and OCI images in CI.
2. Run unit, Testcontainers integration, Buf contract, SAST, Gitleaks, Trivy (image/fs/deps), and audit gates.
3. Publish versioned artifacts, SBOM, and signed provenance.
4. Deploy backward-compatible Flyway database migration after pre-migration DB backup.
5. Roll out application instances with readiness gates and graceful shutdown (`SIGTERM` drain).
6. Run HTTP and gRPC smoke tests.
7. Gradually promote or shift traffic; roll back application image automatically on health or smoke failure (never blindly roll back destructive DB migrations; use forward-fix SQL).

## 19. Official documentation references

- Maven Multi-Module Builds: https://maven.apache.org/guides/mini/guide-multiple-modules.html
- Spring Boot Actuator & Graceful Shutdown: https://docs.spring.io/spring-boot/reference/actuator/endpoints.html
- Spring Cloud Gateway & CircuitBreaker (Resilience4j): https://docs.spring.io/spring-cloud-gateway/reference/
- Spring gRPC: https://docs.spring.io/spring-grpc/reference/
- Buf Protobuf Breaking Change Detection: https://buf.build/docs/breaking/overview
- Flyway: https://documentation.red-gate.com/fd
- GitHub CodeQL: https://docs.github.com/en/code-security/code-scanning/introduction-to-code-scanning/about-code-scanning-with-codeql
- JetBrains Qodana: https://www.jetbrains.com/help/qodana/
- SonarQube: https://docs.sonarsource.com/sonarqube-server/latest/
- Trivy: https://trivy.dev/
- Gitleaks: https://github.com/gitleaks/gitleaks
- Dependabot: https://docs.github.com/en/code-security/dependabot
- Checkov: https://www.checkov.io/1.Welcome/Quick%20Start.html
- Terraform: https://developer.hashicorp.com/terraform/docs
- Prometheus / Grafana / Loki / OpenTelemetry Java: https://opentelemetry.io/docs/languages/java/
- Kubernetes / Helm / Argo CD: https://kubernetes.io/docs/home/

## 20. Definition of done

The DevOps roadmap is complete for this repository only when:

- [x] Every deployable and library module is documented and verified against actual source and POM evidence.
- [x] HTTP, gRPC, Eureka, database, and gateway paths are implemented and end-to-end verified.
- [x] Deployable containers are reproducible and non-root (`appuser`).
- [x] Secrets and database credentials are externalized in `prod` (`application-prod.yml`, `.env.example`).
- [ ] Unit, Testcontainers integration, Buf contract, and CI Compose smoke tests pass in CI.
- [x] DoS rate limiting and Resilience4j circuit breakers are implemented (JWT rotation remaining).
- [ ] SAST (CodeQL/SonarQube/Qodana), Trivy (image/fs/deps), Gitleaks secret detection, and audit/policy checks pass in CI.
- *(Post-roadmap targets — full Prometheus/Grafana/OTel observability, Terraform IaC, CD rollback, Kubernetes networking, and Envoy/Istio service mesh — are tracked in [`FUTURE_PLAN.md`](FUTURE_PLAN.md).)*
