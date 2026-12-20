# Expense Tracker DevOps Implementation Roadmap

## 1. Executive summary

This repository is a Java 21 / Spring Boot 3.5.16 / Spring Cloud 2025.0.3 microservices application with four deployable services (`eureka-service`, `api-gateway`, `profile-service`, `expense-service`) and one shared Protobuf/gRPC library (`grpc-contracts`).

Application implementation and Phase 6 baseline containerization/CI are complete:

- **Completed:** Multi-module Maven reactor, shared Protobuf/gRPC contracts (17 RPCs across `ProfileService` and `ExpenseService`), `profile-service` (REST + gRPC + Flyway `V1`/`V2` + PostgreSQL + EdDSA JWKS endpoint), `expense-service` (REST + 14 gRPC RPCs + Flyway `V1`/`V2` + PostgreSQL), `api-gateway` (WebFlux REST-to-gRPC facade + EdDSA JWKS caching + 4-tier Redis Token Bucket rate limiting + Resilience4j + Eureka `grpc-port` discovery), `68` JUnit 5 Surefire tests + `5` Testcontainers Failsafe ITs, Prometheus/Grafana observability overlay + k6 suite, non-root `@sha256`-pinned multi-stage Dockerfiles + published Docker Hub images (`krrishmahar/<service>:{e0f96fe,latest}`), `compose.yaml`, `buf.yaml` contract check, Compose E2E smoke test, GitHub Actions CI + CodeQL + Gitleaks + Trivy (with `.trivyignore`) + Dependabot + SonarQube workflow, and pre-commit hooks.
- **Current position in roadmap:** **Phases A, B, Step 3 (4-tier Redis rate limiting + Resilience4j), Phase C (CI unit/IT/Buf/Compose smoke), and core Phase G CI security gates (EdDSA JWKS rotation, Gitleaks, Trivy fs/SBOM/container scans, CodeQL, Dependabot, Guava `CVE-2026-102554` fix & `.trivyignore`) are complete (`68` Surefire + `5` Failsafe tests passing).** Remaining active items are enabling CI SonarQube (disable Automatic Analysis in SonarCloud UI), edge CORS/security headers/body size caps, gRPC TLS outside local Compose, security/JPA audit logging, and `SECURITY.md` / branch protection.
- **Strongest immediate priorities (active `PLAN.md`):**
  1. Disable **Automatic Analysis** in SonarCloud (`Administration → Analysis Method`) so `.github/workflows/sonarqube.yml` passes, and enable GitHub branch protection requiring CI/Security/CodeQL checks.
  2. Complete remaining **Phase G hardening**: CORS allowlist + security headers + request body/header size caps at `api-gateway`, gRPC TLS outside local Compose, security/JPA audit logging, and `SECURITY.md`.
  3. Plan the **Spring Boot 4.x / Spring Framework 7.0.9+** migration before `.trivyignore` expires on `2027-06-30` to eliminate the 3 suppressed Spring `6.2.19` CVEs cleanly.
- **Deferred / Future tracks (moved to [FUTURE_PLAN.md](FUTURE_PLAN.md)):** Remaining Observability items (OpenTelemetry distributed tracing, structured JSON logs/Loki, Alertmanager — Prometheus/Grafana dashboards are already added), Terraform IaC (Phase D), Continuous Delivery & rollback (Phase E), and Kubernetes Networking / Envoy & Istio Service Mesh (Phase H).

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
| Parent Maven reactor | Multi-module parent POM (Java 21, Spring Boot `3.5.16`, Spring Cloud `2025.0.3`, Spring gRPC `0.11.0`, `jjwt 0.13.0`, security overrides incl. `guava 33.7.2-jre`) | [`pom.xml`](../pom.xml) |
| Eureka server | Running Spring Eureka server on `:8761` with Actuator probes & Prometheus scrape | [`eureka-service/pom.xml`](../eureka-service/pom.xml), [`application.yml`](../eureka-service/src/main/resources/application.yml) |
| Eureka clients | Configured across `profile-service`, `expense-service` (with `grpc-port` metadata), and `api-gateway` | [`profile-service/application.yml`](../profile-service/src/main/resources/application.yml), [`expense-service/application.yml`](../expense-service/src/main/resources/application.yml), [`api-gateway/application.yml`](../api-gateway/src/main/resources/application.yml) |
| API gateway | Full WebFlux REST-to-gRPC facade (`/api/v1/auth/*`, `/profiles/me`, `/categories`, `/transactions`, `/income`, `/balance`), EdDSA JWKS verification/caching, 4-tier Redis rate limiting, Resilience4j, `GrpcStubResolver` (5s deadline, round-robin) | [`SecurityConfig.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/config/SecurityConfig.java), [`GrpcStubResolver.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/grpc/GrpcStubResolver.java) |
| Profile REST & gRPC | `ProfileController` (`/api/v1/profiles`, ownership-checked), `JwksController` (`/.well-known/jwks.json`), and `ProfileGrpcService` (`Register`, `Login`, `GetProfile`), BCrypt, EdDSA/HS256 JWT keyring | [`ProfileController.java`](../profile-service/src/main/java/com/krrish/expensetracker/profile_service/controller/ProfileController.java), [`ProfileGrpcService.java`](../profile-service/src/main/java/com/krrish/expensetracker/profile_service/grpc/ProfileGrpcService.java) |
| Expense REST & gRPC | `Category`, `Transaction`, `Income`, `Balance` entities/repos (`JOIN FETCH`)/services, 4 REST controllers, 14 gRPC RPCs | [`ExpenseGrpcService.java`](../expense-service/src/main/java/com/krrish/expensetracker/expense_service/grpc/ExpenseGrpcService.java), [`expense-service/pom.xml`](../expense-service/pom.xml) |
| Shared contracts | 17 unary RPC definitions across 6 `.proto` files, generated Java stubs, and `buf.yaml` breaking-change rules | [`expense.proto`](../grpc-contracts/src/main/proto/expense.proto), [`profile.proto`](../grpc-contracts/src/main/proto/profile.proto), [`buf.yaml`](../buf.yaml) |
| PostgreSQL & migrations | Compose `postgres:18-alpine` with per-service password-bearing owner roles + Flyway `V1` & `V2` (performance indexes) migrations + `ddl-auto: validate` | [`compose.yaml`](../compose.yaml), [`entrypoint.sh`](../entrypoint.sh), [`V1__init_profiles.sql`](../profile-service/src/main/resources/db/migration/V1__init_profiles.sql), [`V2__performance_indexes.sql`](../expense-service/src/main/resources/db/migration/V2__performance_indexes.sql) |
| Containers & registry | `@sha256`-pinned non-root multi-stage Dockerfiles (`eclipse-temurin:21-jre-alpine`, `appuser`) + `.dockerignore` + 6-container `compose.yaml` (incl. `redis:7-alpine`), pushed to `docker.io/krrishmahar/<service>:{e0f96fe,latest}` | [`compose.yaml`](../compose.yaml), [`.dockerignore`](../.dockerignore), [`api-gateway/Dockerfile`](../api-gateway/Dockerfile) |
| CI/CD & security workflows | GitHub Actions: `ci.yml` (unit, Testcontainers IT, Buf breaking check, Compose smoke — PASS), `security.yml` (Gitleaks, Trivy fs/SBOM/4 image scans with `.trivyignore` — PASS), `codeql.yml` (PASS), `sonarqube.yml` (needs Automatic Analysis disabled in SonarCloud UI), and `dependabot.yml` | [`.github/workflows/ci.yml`](../.github/workflows/ci.yml), [`.github/workflows/security.yml`](../.github/workflows/security.yml), [`.trivyignore`](../.trivyignore) |
| Static analysis & hooks | `qodana.yaml` (`jetbrains/qodana-jvm-community:2026.3`, JDK 21), CodeQL (`security-extended`), Gitleaks (`.gitleaks.toml`), and `.pre-commit-config.yaml` (`scripts/install-hooks.sh`) | [`qodana.yaml`](../qodana.yaml), [`.gitleaks.toml`](../.gitleaks.toml), [`.pre-commit-config.yaml`](../.pre-commit-config.yaml) |
| IaC | No Terraform or other infrastructure as code | Repository-wide inspection |
| Observability & perf | Actuator probes + `micrometer-registry-prometheus` (`/actuator/prometheus`) on all 4 services, optional Prometheus/Grafana overlay (`observability/compose.observability.yml`), and k6 load/stress/spike/endurance suite (`perf/`); **no** OTel tracing, Loki JSON logs, or Alertmanager yet | [`observability/`](../observability), [`perf/`](../perf) |
| Tests | `68` Surefire tests (`api-gateway`: 36, `profile-service`: 15, `expense-service`: 12, `grpc-contracts`: 5) + `5` Failsafe Testcontainers ITs (`Postgres` + `Redis`) | Module `src/test/` directories |
| Runtime resilience & edge security | 5s gRPC client deadline, graceful shutdown (`30s` + `45s` Compose grace), EdDSA JWKS key rotation with caching, 4-tier Redis rate limiting (`429` + Lua Token Bucket), Resilience4j (`CircuitBreaker`, `TimeLimiter`, `Retry`, `Bulkhead`), Swagger prod lock-down, `/profiles/{email}` ownership `403`; **no** gRPC TLS, CORS/security headers/body size caps, or audit event logging | Codebase inspection |

## 3. Module inventory

| Module | Type | Responsibility | Packaging | Key external dependencies |
|---|---|---|---|---|
| `expense-tracker-parent` | Reactor/POM library | Java 21 and dependency version management (incl. Trivy security overrides) | `pom` | Spring Boot `3.5.16`, Spring Cloud `2025.0.3`, Spring gRPC `0.11.0`, `jjwt 0.13.0`, `springdoc 2.8.5`, `guava 33.7.2-jre` |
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
- Stateless JWT Bearer authentication is enforced at `api-gateway`, `profile-service`, and `expense-service` with zero-downtime key rotation (`kid` headers, EdDSA/Ed25519 keyring + `/.well-known/jwks.json` with caching/min-refetch throttling, and legacy HS256 multi-key fallback).
- Production fail-fast is enforced via `application-prod.yml` in `api-gateway`, `profile-service`, and `expense-service` (no fallback defaults for active JWT keys/secrets, `DB_USERNAME`, or `DB_PASSWORD`).
- `.env` is gitignored and `.env.example` provides a clean template; `entrypoint.sh` provisions least-privilege password-bearing DB owners (`profile_svc_user`, `expense_svc_user`) with `public` schema ownership.
- Gateway controllers derive `ownerEmail` from the authenticated JWT principal (`Authentication.getName()`) rather than trusting request body emails, and `GET /api/v1/profiles/{email}` enforces ownership (`403 Forbidden`).
- Swagger/OpenAPI is disabled and non-public in `prod`.
- CI security gates are active: **Gitleaks** (`.gitleaks.toml` + `.pre-commit-config.yaml`), **CodeQL** (`security-extended`), **Dependabot** (Maven/Docker/Actions), and **Trivy** (filesystem/misconfig/CycloneDX SBOM + all 4 container images). `com.google.guava:guava` (`CVE-2026-102554`) is patched to `33.7.2-jre`, and the 3 unreachable Spring Framework `6.2.19` CVEs (`CVE-2026-47884`, `CVE-2026-47890`, `CVE-2026-47892`) are documented in [`.trivyignore`](../.trivyignore) with `exp:2027-06-30` until the Spring Boot 4.x migration.
- **Remaining security gaps:**
  - **SonarQube CI conflict:** `.github/workflows/sonarqube.yml` fails because SonarCloud has **Automatic Analysis** enabled (disable it in SonarCloud UI: `Administration → Analysis Method`).
  - **Request payload/header size limits & CORS/security headers:** Explicit WebFlux max body/header caps, CORS allowlist, and security headers (CSP, HSTS, X-Frame-Options) are not yet configured at `api-gateway`.
  - **Plaintext internal gRPC:** gRPC TLS is not yet configured outside local Compose.
  - **Spring Boot 4.x upgrade:** Needed before `.trivyignore` expires (`2027-06-30`) to obtain Spring Framework `7.0.9+` OSS fixes (`6.2.20` is commercial-only).
  - **Policies & audit:** `SECURITY.md`, branch protection rules, dependency/license policy, Cosign image signing/provenance, and security/JPA audit logging are not yet added.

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
| P0 | **Resolved** | JWT signing key rotation & EdDSA JWKS | `JwtService`, `JwksController`, `JwksKeyCache`, [`generate-eddsa-keys.sh`](../scripts/generate-eddsa-keys.sh) | Zero-downtime rotation with `kid` headers, JWKS caching/refetch throttling, and HS256 keyring fallback | Rotate keys regularly using `scripts/generate-eddsa-keys.sh` |
| P0 | **Resolved** | Swagger/OpenAPI restricted in `prod` | `application-prod.yml` & `SecurityConfig` in all 3 HTTP services | `/swagger-ui/**` & `/v3/api-docs/**` disabled and non-public when `springdoc.swagger-ui.enabled=false` | Keep disabled in `prod` |
| P0 | **Partial** | CI SAST, Trivy, secret scanning & Dependabot wired (SonarCloud toggle remaining) | [`.github/workflows/security.yml`](../.github/workflows/security.yml), [`codeql.yml`](../.github/workflows/codeql.yml), [`sonarqube.yml`](../.github/workflows/sonarqube.yml), [`.trivyignore`](../.trivyignore), [`dependabot.yml`](../.github/dependabot.yml) | Security Scans (all 6 jobs incl. 4 Trivy container scans), CI, and CodeQL pass on `e0f96fe`; Guava `CVE-2026-102554` fixed (`33.7.2-jre`); 3 unreachable Spring `6.2.19` CVEs temporarily suppressed until `2027-06-30` | Disable Automatic Analysis in SonarCloud UI; plan Spring Boot 4.x upgrade before `2027-06-30` |
| P1 | **Resolved** | Resilience4j circuit breaker, timeout, retry & bulkhead | [`GrpcResilienceExecutor.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/grpc/GrpcResilienceExecutor.java), [`GatewayExceptionHandler.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/exception/GatewayExceptionHandler.java) | Isolates `expenseService` vs `profileService`, prevents cascading stalls, maps `503`/`504` | Tune thresholds with production traffic |
| P1 | **Resolved** | Standardized CI testing (unit, IT, Buf, Compose smoke) | [`.github/workflows/ci.yml`](../.github/workflows/ci.yml), [`buf.yaml`](../buf.yaml), [`compose-smoke-test.sh`](../scripts/compose-smoke-test.sh) | `68` Surefire tests + `5` Failsafe Testcontainers ITs + Buf breaking check + full Compose smoke test all pass on `e0f96fe` | Protect `main` requiring these checks |
| P1 | **Resolved** | Standardized build & graceful shutdown | All modules `1.0.0-SNAPSHOT`, `.mvn/maven.config`, `@sha256` pinned Dockerfiles (`exec java`), `server.shutdown: graceful`, `stop_grace_period: 45s` | Reproducible reactor build and clean `SIGTERM` request draining | Maintain as integration/security steps are added |
| P1 | **Partial** | Plaintext internal gRPC (`GET /profiles/{email}` ownership fixed) | [`api-gateway/application.yml`](../api-gateway/src/main/resources/application.yml), [`ProfileController.java`](../profile-service/src/main/java/com/krrish/expensetracker/profile_service/controller/ProfileController.java) | Ownership check now enforces `403` on `/profiles/{email}`; internal gRPC remains plaintext | Enable gRPC TLS outside local dev |
| P1 | **Open** | Missing audit checks, security policies, and CORS/headers | Repo-wide inspection | No security event audit trail, license/vuln policy, or `SECURITY.md` | Add security/audit logging, dependency/license gate, CORS & security headers, `SECURITY.md` |
| P1 | **Partial** | Prometheus/Grafana metrics & k6 suite added; OTel/Loki/Alertmanager remaining | [`observability/`](../observability), [`perf/`](../perf) | `/actuator/prometheus` enabled on all 4 services with dashboard overlay & k6 suite | Add OpenTelemetry tracing, structured JSON logs/Loki, Alertmanager (see [FUTURE_PLAN.md](FUTURE_PLAN.md)) |
| P2 | **Partial** | CycloneDX SBOM uploaded & images pushed to Docker Hub; signing/provenance missing | [`.github/workflows/security.yml`](../.github/workflows/security.yml), `docker.io/krrishmahar/<service>:{e0f96fe,latest}` | SBOM generated on CI and all 4 scanned images published | Add Cosign image signing/provenance on release tags |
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

### Phase C — CI & Standardized Testing (`Done — 100%`)

**Priority:** P0/P1. **Remaining effort:** 0h (branch protection optional repo setting).

Completed:

- [x] GitHub Actions workflow ([`.github/workflows/ci.yml`](../.github/workflows/ci.yml)) on `push`/`pull_request` to `main` with Java 21 + Maven cache (**PASS** on `e0f96fe`).
- [x] Separated **Unit, Slice, Contract, E2E, Smoke & Perf tests** (`./mvnw -B test` — `68` Surefire tests) and **Testcontainers Integration tests** (`./mvnw -B verify` — `5` Failsafe `*IT.java` tests against PostgreSQL 18 & Redis 7) with Surefire/Failsafe XML report artifacts uploaded (`actions/upload-artifact@v7`).
- [x] **Contract compatibility check:** [`buf.yaml`](../buf.yaml) (`WIRE_JSON` breaking rules on `grpc-contracts/src/main/proto`) wired into `proto-contract-check` CI job via `buf breaking`.
- [x] **End-to-end Compose smoke test:** [`scripts/compose-smoke-test.sh`](../scripts/compose-smoke-test.sh) boots [`compose.yaml`](../compose.yaml), verifies readiness, exercises register -> profile -> category -> income -> transaction -> balance + `429` burst rate limiting, and passes in the `compose-smoke-test` CI job.
- [x] **CI security & SBOM gates:** Trivy (fs/misconfig/CycloneDX SBOM + all 4 built container images with `.trivyignore`), Gitleaks, CodeQL, and Dependabot are wired and passing (detailed in Phase G).

Remaining (repo settings / follow-up):

- [ ] Configure GitHub branch protection requiring CI, Security Scans, and CodeQL checks on `main`.

### Deferred / Future Phases (Moved to [`FUTURE_PLAN.md`](FUTURE_PLAN.md))

Phases **D (Terraform IaC)**, **E (Continuous Delivery & Rollback)**, remaining **F (OpenTelemetry tracing, Loki JSON logs, Alertmanager)**, and **H (Kubernetes Networking, Envoy & Istio Service Mesh)** have been moved to [FUTURE_PLAN.md](FUTURE_PLAN.md) so this roadmap stays focused on immediate application resilience, testing, and DevSecOps gates.

*(Note: Spring Boot Actuator probes, `micrometer-registry-prometheus` `/actuator/prometheus` on all 4 services, optional Prometheus/Grafana overlay in [`observability/`](../observability), and the k6 load-test suite in [`perf/`](../perf) are already in place.)*

### Phase G — DevSecOps, Resilience & Audit Policies (`In Progress — ~75%`)

**Priority:** P0/P1. **Remaining effort:** 8–14 engineering hours (plus planned Spring Boot 4.x upgrade).

Completed:

- [x] `application-prod.yml` (no active JWT/DB secret fallbacks), `.env.example`, least-privilege DB owners (`entrypoint.sh`), BCrypt password hashing, non-root `@sha256`-pinned Dockerfiles.
- [x] **Graceful shutdown & `SIGTERM`:** `exec java` `ENTRYPOINT`, `server.shutdown: graceful`, `timeout-per-shutdown-phase: 30s`, and orderly gRPC channel drain in `GrpcStubResolver`.
- [x] **Zero-downtime JWT key rotation & EdDSA JWKS:** `kid` headers, EdDSA/Ed25519 keyring (`scripts/generate-eddsa-keys.sh`), `/.well-known/jwks.json` endpoint, gateway/expense JWKS caching with min-refetch throttling, and legacy HS256 multi-key fallback.
- [x] **Rate limiting against DoS:** 4-tier Redis Token Bucket rate limiting (`auth`, `read`, `write`, `report`) via `token_bucket.lua` + `GatewayRateLimitWebFilter` (`429` + `Retry-After` + `X-RateLimit-*`).
- [x] **Circuit breaker & bulkhead:** Resilience4j (`CircuitBreaker`, `TimeLimiter`, `Retry`, `Bulkhead`) integrated in `api-gateway` around `profileService` and `expenseService` gRPC calls with `503`/`504` mapping.
- [x] **SAST (CodeQL + SonarQube workflow):** `.github/workflows/codeql.yml` (`security-extended`, **PASS** on `e0f96fe`), `.github/workflows/sonarqube.yml`, and local `qodana.yaml` (`jetbrains/qodana-jvm-community:2026.3`, JDK 21).
- [x] **Trivy (Primary, Secondary & Dependencies) + Dependabot:** `.github/workflows/security.yml` runs `trivy-fs-and-sbom` (vuln, misconfig, CycloneDX SBOM upload) and `trivy-container-images` across all 4 built images (**PASS** on `e0f96fe`). `pom.xml` pins security overrides (`tomcat 10.1.59`, `netty 4.1.137.Final`, `jackson-bom 2.21.7`, `postgresql 42.7.12`, `freemarker 2.3.35`, `commons-lang3 3.18.0`, `log4j2 2.25.5`, `bouncycastle 1.85`, `httpcore5 5.4.3`, `httpclient5 5.6.3`, `guava 33.7.2-jre` fixing `CVE-2026-102554`). [`.trivyignore`](../.trivyignore) temporarily suppresses the 3 unreachable Spring `6.2.19` CVEs (`CVE-2026-47884`, `CVE-2026-47890`, `CVE-2026-47892`) until `2027-06-30`. `.github/dependabot.yml` tracks Maven, Docker, and GitHub Actions weekly.
- [x] **Secret detection:** **Gitleaks** (`.gitleaks.toml`) runs in GitHub Actions (**PASS** on `e0f96fe`) and via `.pre-commit-config.yaml` (`scripts/install-hooks.sh`).
- [x] **Docker Hub publication (manual push):** All 4 Trivy-verified images pushed to `docker.io/krrishmahar/<service>:{e0f96fe,latest}`.

Remaining:

- [ ] **SonarCloud Automatic Analysis toggle:** Turn off Automatic Analysis in SonarCloud UI (`Administration → Analysis Method`) so `.github/workflows/sonarqube.yml` passes.
- [ ] **Spring Boot 4.x migration (before `2027-06-30`):** Upgrade Spring Boot `3.5.16` -> `4.x` (Spring Framework `7.0.9+`) + Spring Cloud/gRPC/SpringDoc to remove the 3 `.trivyignore` entries cleanly (`6.2.20` is commercial-only).
- [ ] **Edge hardening:** Request body/header size caps, CORS allowlist, and explicit security headers at `api-gateway`.
- [ ] **Config, TLS & policies:** Add `SECURITY.md`, GitHub branch protection rules, gRPC TLS outside local Compose, and vulnerability severity SLA & exception policy.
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
| 6 | Implement **JWT key rotation** (`kid` + EdDSA JWKS + caching + HS256 fallback) | **Done** | Must | P0 | 0h | 1 |
| 7 | Add **standardized tests** in CI: Buf proto checks, Compose smoke tests, E2E/contract/smoke/perf tests | **Done** | Must | P0 | 0h | 4, 5 |
| 8 | Add **DevSecOps CI gates**: **Trivy** (container/fs/SBOM + `.trivyignore` + Guava fix), **CodeQL**, **SonarQube workflow**, **Gitleaks**, **Dependabot**, pre-commit hook | **Partial** | Must | P0/P1 | 1–2h (SonarCloud UI toggle + `SECURITY.md`/branch protection) | 2, 7 |
| 9 | Add gRPC TLS outside local Compose, CORS/security headers/body caps, and security/JPA audit logging | **Remaining** | Should | P1 | 6–10h | 4, 6 |
| 10 | Upgrade **Spring Boot 3.5.16 -> 4.x** (Spring Framework `7.0.9+`) to clear `.trivyignore` before `2027-06-30` | **Remaining** | Must | P1 | 8–16h | 8 |
| 11+ | **Future tracks** (Remaining Observability OTel/Loki/Alerts, Terraform IaC, CD/Rollback, Kubernetes Networking & Envoy/Istio) | **Deferred** | Should/Future | P1–P3 | See `FUTURE_PLAN.md` | 4–10 |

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
| Phase C: CI unit/IT + Buf + Compose smoke tests | 0h (**Done**) | Completed |
| JWT rotation (EdDSA JWKS) + Trivy/CodeQL/Gitleaks/Dependabot | 0h (**Done**; SonarCloud Automatic Analysis toggle pending) | Completed |
| gRPC TLS, CORS/headers/body limits, `SECURITY.md` & audit logging | 6–10h | ~1 week |
| Spring Boot 4.x upgrade (clear `.trivyignore` before `2027-06-30`) | 8–16h | 1–2 weeks |
| Deferred tracks (OTel/Loki/Alerts, Terraform IaC, CD, K8s Networking, Envoy/Istio) | See [`FUTURE_PLAN.md`](FUTURE_PLAN.md) | After active scope |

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
- [x] Profile, expense, and gateway behavior has unit/slice/WebFlux/gRPC/E2E/contract/smoke test coverage (`68` Surefire tests) + Testcontainers Postgres/Redis integration tests (`5` Failsafe ITs).
- [x] Each deployable has Actuator liveness/readiness, metrics, and Prometheus scrape endpoint; domain services expose gRPC health.
- [x] Compose has named, health-checked services and persistent database volumes.
- [x] Database migrations are versioned with Flyway (`V1` + `V2` indexes) and validated by Hibernate.
- [x] All module versions and POM metadata are unified (`1.0.0-SNAPSHOT`), and graceful shutdown is configured.
- [x] `.proto` compatibility (Buf) and CI Compose smoke tests pass in GitHub Actions.
- [ ] GitHub Actions enforces SAST (CodeQL PASS; SonarQube pending Automatic Analysis toggle), Trivy (image/fs/SBOM PASS with `.trivyignore`), Gitleaks (PASS), and audit gates.
- [x] API gateway enforces 4-tier DoS rate limiting (`429`) and Resilience4j circuit breakers/timeouts/retries/bulkheads, and prod Swagger is locked down (CORS/security headers & body size caps remaining).
- [x] JWT signing supports zero-downtime key rotation (`kid` + EdDSA JWKS + caching + HS256 fallback).
- [ ] Public traffic uses TLS; internal gRPC uses HTTP/2 and TLS outside local development.
- *(Post-roadmap observability, CD rollback, and Kubernetes/Istio acceptance criteria live in [`FUTURE_PLAN.md`](FUTURE_PLAN.md).)*

## 15. Testing and validation strategy

| Test level | Current state | Scope | Tools |
|---|---|---|---|
| **Unit** | **Done** (`68` Surefire tests incl. slice/contract/E2E/smoke/perf) | JWT/EdDSA/JWKS, password, profile, domain, validation, `BigDecimal` math, mappers, plain-Java rate limiters, Resilience4j operators | JUnit 5, Mockito, AssertJ, StepVerifier |
| **Slice / WebFlux / WebMvc** | **Done** (`GatewayWebFluxTest`, `ProfileControllerTest`, `JwksControllerTest`) | Gateway routing, JWT/JWKS filter, exception mapping, ownership `403`, Swagger prod lock-down, circuit-open `503` | Spring Boot `WebTestClient`, `MockMvc` |
| **gRPC In-Process** | **Done** (`ProfileGrpcServiceTest`, `ExpenseGrpcServiceTest`, `GrpcContractsTest`) | Server RPCs, proto contracts, and gRPC exception interceptor | `grpc-inprocess`, Spring gRPC |
| **Integration** | **Done** (`ProfileRepositoryIT`, `ExpenseRepositoryIT`, `RedisRateLimiterIT` — `5` Failsafe ITs in CI) | Real PostgreSQL + Flyway `V1`/`V2` migrations + JPA queries; Real Redis 7 Lua + multi-instance `429` | Testcontainers (`postgres:18-alpine`, `redis:7-alpine`) + Failsafe (`*IT.java`) |
| **Contract** | **Done** (`proto-contract-check` job in `ci.yml`) | `.proto` breaking-change checks | `buf breaking` (`buf.yaml`) |
| **Smoke** | **Done** (`compose-smoke-test` job in `ci.yml`) | End-to-end Compose boot, health probes, register/login/category/tx/balance + `429` burst | Docker Compose + [`scripts/compose-smoke-test.sh`](../scripts/compose-smoke-test.sh) |
| **Resilience & Perf** | **Done** (`GrpcResilienceExecutorTest`, `ResilienceAndRateLimitPerfTest`, [`perf/k6/`](../perf/k6)) | Circuit breaker trip/recovery, TimeLimiter, Retry, Bulkhead, 4-tier rate-limit `429`, k6 load/stress/spike/endurance | `WebTestClient`, `StepVerifier`, Testcontainers, k6 |
| **Container & Security** | **Done** (SonarCloud toggle pending) | Non-root `@sha256` images, CVE scan + SBOM, SAST, secret scan, Dependabot | Trivy (`security.yml` + `.trivyignore`), CodeQL, SonarQube, Gitleaks |

## 16. Security & resilience checklist

- [x] Remove fallback JWT and database credentials from production (`application-prod.yml`).
- [x] Use separate database users with least-privilege ownership (`entrypoint.sh`).
- [x] Store passwords with BCrypt.
- [x] Run containers as non-root (`appuser` in Alpine JRE 21).
- [x] **Rotate JWT signing keys** (`kid` + EdDSA JWKS + caching + HS256 multi-key fallback).
- [x] **Add gateway rate limiting** (4-tier Redis Token Bucket; request size limits remaining).
- [x] **Add Resilience4j circuit breakers** across gateway gRPC calls.
- [x] Add ownership check to `GET /api/v1/profiles/{email}` (strong password policy remaining).
- [x] Protect/disable Swagger UI and `/v3/api-docs` outside development.
- [ ] Enforce security headers and CORS allowlists at `api-gateway`.
- [ ] Use TLS for public HTTPS and deployed internal gRPC.
- [x] Wire **SAST** (CodeQL PASS; SonarQube workflow wired, pending Automatic Analysis toggle in SonarCloud UI).
- [x] Wire **Trivy** (primary container image scan, secondary repo/misconfig scan, CycloneDX SBOM + `.trivyignore` + Guava `33.7.2-jre` fix) and **Dependabot**.
- [x] Wire **Gitleaks** secret detection (CI + pre-commit hook) and CycloneDX SBOM upload (`audit`/license policy & JPA audit logs remaining).
- [ ] Add `SECURITY.md`, branch protection rules, and vulnerability severity/exception policy.
- [ ] Use GitHub OIDC instead of stored cloud keys when cloud deployment begins.

## 17. Observability baseline (Active vs. Future)

- **Active now:** Spring Boot Actuator liveness/readiness (`/actuator/health/liveness`, `/actuator/health/readiness`), `/actuator/info`, `/actuator/metrics`, **`/actuator/prometheus`** (`micrometer-registry-prometheus` on all 4 services), optional Prometheus/Grafana overlay ([`observability/compose.observability.yml`](../observability/compose.observability.yml)), k6 suite ([`perf/`](../perf)), and gRPC health checks.
- **Deferred to [`FUTURE_PLAN.md`](FUTURE_PLAN.md):** OpenTelemetry distributed trace propagation, structured JSON logs, Loki log aggregation, and Alertmanager rules.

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
- [x] Unit, Testcontainers integration, Buf contract, and CI Compose smoke tests pass in CI (`e0f96fe`).
- [x] DoS rate limiting, Resilience4j circuit breakers, and zero-downtime JWT key rotation (EdDSA JWKS) are implemented.
- [ ] SAST (CodeQL PASS; SonarQube pending Automatic Analysis toggle), Trivy (image/fs/SBOM PASS with `.trivyignore`), Gitleaks (PASS), and audit/policy checks pass in CI.
- *(Post-roadmap targets — full Prometheus/Grafana/OTel observability, Terraform IaC, CD rollback, Kubernetes networking, and Envoy/Istio service mesh — are tracked in [`FUTURE_PLAN.md`](FUTURE_PLAN.md).)*
