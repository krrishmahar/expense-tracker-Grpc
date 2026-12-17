# Expense Tracker DevOps Implementation Roadmap

## 1. Executive summary

This repository is a Java 21 / Spring Boot 3.5.16 / Spring Cloud 2025.0.3 microservices application with four deployable services (`eureka-service`, `api-gateway`, `profile-service`, `expense-service`) and one shared Protobuf/gRPC library (`grpc-contracts`).

Application implementation and Phase 6 baseline containerization/CI are complete:

- **Completed:** Multi-module Maven reactor, shared Protobuf/gRPC contracts (17 RPCs across `ProfileService` and `ExpenseService`), `profile-service` (REST + gRPC + Flyway + PostgreSQL), `expense-service` (REST + 14 gRPC RPCs + Flyway + PostgreSQL), `api-gateway` (WebFlux REST-to-gRPC facade + JWT edge verification + Eureka `grpc-port` discovery), 24 JUnit 5 unit/slice/WebFlux/in-process gRPC tests, Spring Boot Actuator probes/metrics, non-root multi-stage Dockerfiles, full-stack `compose.yaml`, `.env.example` + `application-prod.yml`, `qodana.yaml`, and baseline GitHub Actions CI (`.github/workflows/ci.yml`).
- **Current position in roadmap:** **Phase A & B are largely complete; the repository is actively transitioning through Phase C (CI & standardized testing) and Phase G (DevSecOps & runtime resilience) alongside Phase F (Observability).**
- **Strongest immediate priorities before cloud deployment:**
  1. Complete **build & runtime resilience standardization** (align module versions `0.0.1-SNAPSHOT` -> `1.0.0-SNAPSHOT`, add graceful shutdown, circuit breakers, and gateway DoS rate limiting).
  2. Harden **identity & API security** (JWT key rotation with `kid`/multi-key verification, `GET /api/v1/profiles/{email}` ownership enforcement, Swagger prod restriction, CORS/security headers, gRPC TLS outside local Compose).
  3. Complete **standardized tests & CI security gates** (Testcontainers PostgreSQL integration tests, Compose smoke tests in CI, Buf proto compatibility checks, SAST via CodeQL/SonarQube/Qodana, Trivy container/filesystem/dependency vulnerability scanning, Gitleaks secret detection, Dependabot, SBOM/provenance, and audit/policy checks).
  4. Expand **observability** (Prometheus scraping, OpenTelemetry tracing, structured JSON logs with correlation IDs, Grafana/Loki/Alertmanager) before Terraform IaC (Phase D), Continuous Delivery (Phase E), and optional Kubernetes (Phase H).

The repository should still not jump directly to Kubernetes or complex cloud topologies before CI security gates, resilience controls, integration/smoke tests, and observability are in place.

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
| Tests | 24 JUnit 5 tests (`api-gateway`: 6, `profile-service`: 9, `expense-service`: 9) covering unit, slice, WebFlux, and in-process gRPC; no Testcontainers integration, Buf contract, or CI smoke tests yet | Module `src/test/` directories |
| Runtime resilience & edge security | 5s gRPC client deadline exists; **no** JWT rotation, circuit breaker, graceful shutdown, gateway rate limiting, gRPC TLS, or audit event logging | Codebase inspection |

## 3. Module inventory

| Module | Type | Responsibility | Packaging | Key external dependencies |
|---|---|---|---|---|
| `expense-tracker-parent` | Reactor/POM library | Java 21 and dependency version management | `pom` | Spring Boot `3.5.16`, Spring Cloud `2025.0.3`, Spring gRPC `0.11.0`, `jjwt 0.12.6`, `springdoc 2.8.5` |
| `eureka-service` | Deployable service (`1.0.0-SNAPSHOT`) | Eureka registry | Executable JAR | Eureka Server, Actuator |
| `api-gateway` | Deployable service (`0.0.1-SNAPSHOT`) | Public HTTP entry point, JWT edge validation, REST-to-gRPC facade | Executable JAR | WebFlux gateway, Security, Validation, Actuator, Eureka client, JJWT, Springdoc WebFlux, `grpc-contracts`, Spring gRPC client, test starters |
| `profile-service` | Deployable service (`1.0.0-SNAPSHOT`) | User registration, login, profile lookup, JWT issuance | Executable JAR | Web, JPA, Security, Validation, Actuator, Flyway, PostgreSQL, JJWT, Eureka, Spring gRPC, Springdoc, test starters |
| `expense-service` | Deployable service (`0.0.1-SNAPSHOT`) | Categories, transactions, income, balance | Executable JAR | Web, JPA, Security, Validation, Actuator, Flyway, PostgreSQL, JJWT, Eureka, Spring gRPC, Springdoc, test starters |
| `grpc-contracts` | Shared library (`1.0.0-SNAPSHOT`) | Protobuf schemas and generated Java/gRPC code | JAR | `grpc-protobuf`, `grpc-stub`, `protobuf-java-util`, `protobuf-maven-plugin` |

The `grpc-contracts` module is a shared library. `eureka-service`, `api-gateway`, `profile-service`, and `expense-service` are deployables. The parent POM is not deployed as an application.

## 4. Current-state DevOps assessment

### Build and packaging

- Java 21 is standardized in the root POM (`<java.version>21</java.version>`) and Maven modules. (Note: hosts with system `JAVA_HOME` pointing to an older JDK must export `JAVA_HOME` to Java 21 when running `./mvnw`.)
- Maven Wrapper (`3.9.16`) is configured at the root and in modules.
- Root [`pom.xml`](../pom.xml) centralizes Spring Boot, Spring Cloud, Spring gRPC, JJWT, Springdoc, gRPC, and Protobuf versions.
- **Standardized build — mostly complete, with minor drift:** `./mvnw -B clean verify` builds `grpc-contracts` and all 4 deployables consistently, and multi-stage `Dockerfile`s build runnable `eclipse-temurin:21-jre-alpine` images. However, `api-gateway` and `expense-service` remain at `0.0.1-SNAPSHOT` while parent/other modules are `1.0.0-SNAPSHOT`, `api-gateway/pom.xml` has an empty `<name/>` tag, `.mvn/maven.config` is not configured, and `Dockerfile`s pass `-DskipTests` (relying on CI running `./mvnw -B clean verify` separately).
- `qodana.yaml` exists for local/IDE static analysis, but no Maven quality/audit plugin (Checkstyle, SpotBugs, OWASP Dependency-Check, CycloneDX SBOM) or CI SAST job is wired yet.

### Application and distributed systems

- `profile-service` exposes REST on `:8081` and gRPC on `:9091`.
- `expense-service` exposes REST on `:8082` and gRPC on `:9092` (14 unary RPCs).
- `api-gateway` exposes public HTTP on `:8080` and translates REST calls to gRPC via `GrpcStubResolver` (Eureka `grpc-port` discovery with round-robin selection and static fallback).
- `GrpcStubResolver` sets a 5-second gRPC deadline (`withDeadlineAfter(5, TimeUnit.SECONDS)`).
- Spring Boot Actuator (`/actuator/health/liveness`, `/actuator/health/readiness`, `/actuator/info`, `/actuator/metrics`) and Spring gRPC health checks are enabled.
- **Missing resilience controls:**
  - **No circuit breaker** (no Resilience4j / Spring Cloud CircuitBreaker around gRPC calls or fallback/bulkhead policies).
  - **No retry / idempotency policy** for transient gRPC failures.
  - **No graceful shutdown:** `server.shutdown: graceful` and `spring.lifecycle.timeout-per-shutdown-phase` are not configured in any `application*.yml`, and `GrpcStubResolver.destroy()` calls `ManagedChannel::shutdownNow` rather than `shutdown()` + `awaitTermination()`.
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
| P0 | **Open** | No rate limiting against DoS | [`api-gateway/pom.xml`](../api-gateway/pom.xml), [`SecurityConfig.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/config/SecurityConfig.java) | Public endpoints (`/auth/login`, `/register`, APIs) exposed to brute-force & DoS | Add gateway rate limiting (`RequestRateLimiter`/Bucket4j) + body size limits |
| P0 | **Open** | No JWT signing key rotation | `JwtService` in gateway, profile, and expense | Compromised key or key rollover invalidates all active tokens with no grace window | Add `kid` header + dual/multi-key verification list (or asymmetric JWKS) |
| P0 | **Open** | Swagger/OpenAPI exposed publicly (`permitAll`) | `SecurityConfig` in all 3 HTTP services | Exposes full API schema publicly in production | Disable or authenticate `/swagger-ui/**` and `/v3/api-docs/**` in `prod` |
| P0 | **Open** | No SAST, Trivy, or secret scanning in CI | [`.github/workflows/ci.yml`](../.github/workflows/ci.yml) (`qodana.yaml` exists only locally) | Vulnerable dependencies, container CVEs, code flaws, or leaked secrets can merge | Add Trivy (image + fs + deps), Gitleaks, CodeQL/SonarQube/Qodana, Dependabot |
| P1 | **Open** | No circuit breaker or graceful shutdown | [`GrpcStubResolver.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/grpc/GrpcStubResolver.java), `application*.yml` | Cascading failures when downstream gRPC stalls; dropped in-flight requests on restart | Add Resilience4j circuit breakers, `server.shutdown: graceful`, and graceful gRPC channel drain |
| P1 | **Partial** | Standardized test gaps (unit/slice/gRPC done; integration/smoke/contract missing) | 24 tests in `src/test/`; no Testcontainers, Buf, or Compose smoke job | Real Postgres/Flyway regressions, proto breaks, or broken Docker wiring can slip into `main` | Add Testcontainers Postgres integration tests, Buf breaking check, and CI Compose smoke tests |
| P1 | **Partial** | Standardized build minor drift | `api-gateway` & `expense-service` at `0.0.1-SNAPSHOT`, empty `<name/>` in `api-gateway/pom.xml` | Inconsistent artifact versions and blank reactor name | Align all modules to `1.0.0-SNAPSHOT`, set `<name>`, add `.mvn/maven.config` |
| P1 | **Open** | Plaintext internal gRPC & `GET /profiles/{email}` enumeration | [`api-gateway/application.yml`](../api-gateway/src/main/resources/application.yml), [`ProfileController.java`](../profile-service/src/main/java/com/krrish/expensetracker/profile_service/controller/ProfileController.java) | Unencrypted internal gRPC; direct profile lookup lacks ownership check | Enable gRPC TLS outside local dev; restrict `/{email}` to owner or internal-only |
| P1 | **Open** | Missing audit checks, security policies, and CORS/headers | Repo-wide inspection | No security event audit trail, license/vuln policy, or `SECURITY.md` | Add security/audit logging, dependency/license gate, CORS & security headers, `SECURITY.md` |
| P1 | **Open** | Observability limited to Actuator probes & basic metrics | `application.yml` files | No distributed traces, Prometheus scrape, JSON correlation logs, or alerts | Add `micrometer-registry-prometheus`, OpenTelemetry, JSON logs + trace IDs, Grafana/Loki |
| P2 | **Open** | No SBOM, image signing/provenance, or artifact publishing | [`.github/workflows/ci.yml`](../.github/workflows/ci.yml) | Software supply chain not verifiable | Generate CycloneDX/Syft SBOM, provenance, and Cosign signatures on release images |
| P2 | **Open** | No backup/restore or CD/rollback pipeline | [`compose.yaml`](../compose.yaml) | Data loss risk and manual deployments | Add tested DB backup/restore runbook and CD promotion/rollback |
| P3 | **Open** | Terraform IaC and Kubernetes/Helm not present | Repo-wide inspection | Appropriate to defer until CI, DevSecOps, and observability gates pass | Adopt Terraform (Phase D) then Kubernetes (Phase H) only if justified |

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
| OpenTelemetry + Prometheus/Grafana | Tracing, metrics, dashboards | Micrometer-only | Adopt after CI & DevSecOps gates |
| Terraform | Cloud IaC | Pulumi / manual setup | Adopt in Phase D |
| Kubernetes + Helm + Argo CD | Future orchestration & GitOps | ECS / Docker Compose VM | Future only (Phase H) after scale/operations need |

## 9. Complete phased roadmap

### Phase A — Development and build standardization (`Mostly Done — ~80%`)

**Priority:** P0/P1. **Remaining effort:** 4–8 engineering hours.

Completed:

- [x] Java 21 standardized across root and module POMs; Maven Wrapper (`3.9.16`) verified.
- [x] Root POM centralizes BOMs (`spring-cloud-dependencies`, `spring-grpc-dependencies`, `jjwt`, `springdoc`).
- [x] Unit, slice, WebFlux, and in-process gRPC tests added (`24` JUnit 5 tests across 3 services).
- [x] Flyway dependencies and `V1` migrations added; `hibernate.ddl-auto` set to `validate`.
- [x] Environment variables externalized with `application-prod.yml` failing fast when secrets are absent.
- [x] Local startup, ports, Flyway, and E2E walkthrough documented (`README.md`, `docs/*`).

Remaining:

- [ ] Align module versions (`api-gateway` and `expense-service` from `0.0.1-SNAPSHOT` to `1.0.0-SNAPSHOT`), set `<name>api-gateway</name>` in `api-gateway/pom.xml`, and add `.mvn/maven.config`.
- [ ] Add **graceful shutdown** (`server.shutdown: graceful`, `spring.lifecycle.timeout-per-shutdown-phase: 30s`, and orderly `ManagedChannel.shutdown()`/`awaitTermination` in `GrpcStubResolver`).
- [ ] Add Testcontainers PostgreSQL integration tests (validating Flyway + JPA queries against real Postgres).
- [ ] Enforce ownership check on `GET /api/v1/profiles/{email}` and restrict Swagger/OpenAPI exposure in `prod`.

### Phase B — Containerization (`Done — ~95%`)

**Priority:** P0. **Remaining effort:** 1–2 engineering hours.

Completed:

- [x] Multi-stage Dockerfiles (`maven:3.9-eclipse-temurin-21` -> `eclipse-temurin:21-jre-alpine`) for all 4 deployables.
- [x] Non-root container user (`appuser:appgroup`) and container JVM ergonomics (`-XX:MaxRAMPercentage=75.0`).
- [x] Actuator readiness/liveness health endpoints and Docker Compose health checks (`service_healthy`).
- [x] Full-stack `compose.yaml` (Postgres + Eureka + Profile + Expense + Gateway) with named `pg_data` volume.
- [x] `.dockerignore` excluding `.git`, `.env*`, `target/`, IDE/docs files.

Remaining:

- [ ] Pin base image digests or immutable release tags and ensure `ENTRYPOINT` uses `exec java ...` so `SIGTERM` reaches the JVM directly for graceful shutdown.

### Phase C — CI & Standardized Testing (`In Progress — ~35%`)

**Priority:** P0/P1. **Remaining effort:** 8–14 engineering hours.

Completed:

- [x] GitHub Actions workflow (`.github/workflows/ci.yml`) on `push`/`pull_request` to `main` with Java 21 + Maven cache.
- [x] Runs `./mvnw -B clean verify` (Protobuf generation, compile, 24 unit/slice/gRPC tests, packaging) and builds all 4 Docker images.

Remaining:

- [ ] Add **standardized test stages** in CI:
  - Unit & slice tests (`mvn test`),
  - Integration tests with **Testcontainers** (`mvn verify` / Failsafe `*IT.java`),
  - **Contract compatibility** check for `.proto` files (`buf breaking`),
  - **Smoke test** stage spinning up `compose.yaml` and executing end-to-end HTTP + gRPC + Flyway/Actuator health checks.
- [ ] Add **CI security & audit gates** (SAST, Trivy primary/secondary/deps/container scanning, Gitleaks secret detection, Dependabot — detailed in Phase G).
- [ ] Publish JUnit/Surefire/Failsafe test reports and SBOM/provenance artifacts; configure branch protection on `main`.

### Phase D — Infrastructure as Code (`Not Started — 0%`)

**Priority:** P1/P2. **Effort:** 20–40 engineering hours. **Should have**

Tasks:

- [ ] Decide target cloud and deployment unit (single EC2/VM Compose vs AWS ECS Fargate) before writing Terraform modules.
- [ ] Define VPC, public/private subnets, routing, security groups, load balancer, application compute, managed PostgreSQL, DNS, and ACM TLS certificates.
- [ ] Store secrets in AWS Secrets Manager / SSM Parameter Store; configure remote state locking (S3 + DynamoDB or equivalent).
- [ ] Add Checkov IaC scanning in CI and document destroy/recreate & state recovery.

### Phase E — Continuous delivery (`Not Started — 0%`)

**Priority:** P1/P2. **Effort:** 10–20 engineering hours. **Should have**

Tasks:

- [ ] Define `dev`, `staging`, and `prod` environments with immutable OCI tags/digests and GitHub OIDC authentication.
- [ ] Run Flyway migrations as a backward-compatible, pre-backup-protected release step.
- [ ] Gate promotion on Actuator readiness + HTTP/gRPC smoke tests and implement automated rollback on failure.

### Phase F — Observability (`Started — ~20%`)

**Priority:** P1 (core metrics P0 in prod). **Remaining effort:** 14–20 engineering hours.

Completed:

- [x] Spring Boot Actuator `health` (`livenessstate`, `readinessstate`), `info`, and `metrics` exposed on all 4 services.
- [x] Spring gRPC health service enabled on `profile-service` and `expense-service`.

Remaining:

- [ ] Add `micrometer-registry-prometheus` (`/actuator/prometheus`) and export JVM, HTTP, HikariCP, JPA, Eureka, Resilience4j, and gRPC metrics.
- [ ] Add Micrometer Tracing / OpenTelemetry context propagation across WebFlux -> gRPC -> JDBC.
- [ ] Emit structured JSON logs with service name, `traceId`, `spanId`, `requestId`, route, status, and duration (no raw JWTs/passwords).
- [ ] Add Prometheus + Grafana dashboards, Loki (after JSON log schema is finalized), and Alertmanager rules.

### Phase G — DevSecOps, Resilience & Audit Policies (`Started — ~15%`)

**Priority:** P0/P1. **Remaining effort:** 16–26 engineering hours. **Must/Should have**

Completed:

- [x] `application-prod.yml` (no JWT/DB secret fallbacks), `.env.example`, least-privilege DB owners (`entrypoint.sh`), BCrypt password hashing, non-root Dockerfiles.
- [x] Local Qodana config (`qodana.yaml` targeting `jetbrains/qodana-jvm-community:2026.3`, JDK 21).

Remaining:

- [ ] **JWT key rotation:** Support `kid` header + list of active/previous verification keys in `JwtProperties`/`JwtService` (or asymmetric RS256/EdDSA with JWKS) so keys rotate cleanly with zero downtime.
- [ ] **Rate limiting against DoS:** Add `api-gateway` rate limiting (Spring Cloud Gateway `RequestRateLimiter` or Bucket4j per IP/user, stricter on `/api/v1/auth/login` and `/register`) plus request body/header size caps.
- [ ] **Circuit breaker & bulkhead:** Integrate Resilience4j (`spring-cloud-starter-circuitbreaker-reactor-resilience4j`) in `api-gateway` around `profile-service` and `expense-service` gRPC calls with bounded timeouts/retries and clean `503` mapping.
- [ ] **Graceful shutdown:** Enable `server.shutdown: graceful` and orderly gRPC channel/server termination across all services.
- [ ] **SAST:** Wire **CodeQL** (`.github/workflows/codeql.yml`) and **Qodana** / **SonarQube** in CI with quality gates.
- [ ] **Trivy (Primary, Secondary & Dependencies):**
  - *Primary:* Trivy container image scan on all 4 built images (block `CRITICAL`/`HIGH` unfixed/fixable CVEs per policy).
  - *Secondary:* Trivy filesystem/repo scan (`trivy fs` / misconfiguration scan on `Dockerfile`s, `compose.yaml`, future Terraform).
  - *Dependencies:* Trivy dependency/SBOM vulnerability scan (`pom.xml` / CycloneDX SBOM) + **Dependabot** automated dependency PRs.
- [ ] **Secret detection:** Add **Gitleaks** in GitHub Actions (scanning commit diffs/history) and optional local pre-commit hook.
- [ ] **Config & policies:** Add `SECURITY.md`, branch protection rules, CORS allowlist + security headers at `api-gateway`, restrict Swagger UI in `prod`, enforce gRPC TLS outside local Compose, and define vulnerability severity SLA & exception policy.
- [ ] **Audit checks:** Enable dependency/license audit checks in CI, add Spring Data JPA / security audit logging (auth failures, token errors, mutations with actor & timestamp without sensitive payloads), and audit exposed Actuator/Swagger endpoints.

### Phase H — Orchestration and scaling (`Not Started — Future, 0%`)

**Priority:** P2/P3. **Effort:** 30–60 engineering hours. **Future**

Tasks:

- [ ] Adopt Kubernetes + Helm only after application CI, DevSecOps, observability, and cloud IaC are stable.
- [ ] Define Deployments, Services, Ingress, NetworkPolicies, PodDisruptionBudgets, resource requests/limits, and metric-driven HPA.
- [ ] Replace Eureka with Kubernetes DNS/Services (or explicitly justify retaining it) and consider Argo CD once Helm promotion matures.

## 10. Prioritized task breakdown (Current & Remaining)

| ID | Task | Status | Class | Priority | Remaining Effort | Depends on |
|---|---|---|---|---|---|---|
| 1 | Implement `profile-service`, `expense-service`, `api-gateway`, and 24 unit/slice/gRPC tests | **Done** | Must | P0 | 0h | — |
| 2 | Add Flyway migrations, Actuator probes, `application-prod.yml`, Dockerfiles, Compose, baseline CI | **Done** | Must | P0 | 0h | 1 |
| 3 | Standardize POM versions (`1.0.0-SNAPSHOT`), `<name>`, `.mvn/maven.config`, `exec java` entrypoint, and **graceful shutdown** | **Partial** | Must | P0 | 3–4h | 2 |
| 4 | Harden `api-gateway`: **DoS rate limiting**, **Resilience4j circuit breakers**, CORS/security headers, Swagger prod lock-down | **Remaining** | Must | P0 | 6–10h | 3 |
| 5 | Implement **JWT key rotation** (`kid` + multi-key verification) and `GET /profiles/{email}` ownership guard | **Remaining** | Must | P0 | 4–6h | 1 |
| 6 | Add **standardized tests** in CI: Testcontainers Postgres integration tests, Buf proto checks, Compose smoke tests | **Partial** | Must | P0 | 6–10h | 2, 3 |
| 7 | Add **DevSecOps CI gates**: **Trivy** (container/fs/deps), **SAST** (CodeQL / SonarQube / Qodana), **Gitleaks**, Dependabot, **audit & license checks**, `SECURITY.md` | **Partial** | Must | P0/P1 | 6–10h | 2, 6 |
| 8 | Add gRPC TLS outside local Compose and security/JPA audit logging | **Remaining** | Should | P1 | 4–8h | 4, 5 |
| 9 | Add **observability stack**: Prometheus, OpenTelemetry tracing, structured JSON logs + correlation IDs, Grafana/Loki/Alertmanager | **Partial** | Should | P1 | 14–20h | 3, 6 |
| 10 | Add **Terraform IaC** (Phase D) + Checkov + managed Postgres/secrets | **Remaining** | Should | P1/P2 | 20–40h | 7, 9 |
| 11 | Add **Continuous Delivery & rollback** (Phase E) + SBOM/Cosign image signing | **Remaining** | Should | P1/P2 | 10–20h | 7, 10 |
| 12 | Evaluate **Kubernetes / Helm / Argo CD** (Phase H) | **Remaining** | Future | P3 | 30–60h | 9–11 and scale need |

## 11. Dependencies and sequencing

```mermaid
flowchart LR
    Done[Phases 1-6 Done:<br/>Services, Flyway, Docker, Basic CI] --> BuildStd[Build Cleanup &<br/>Graceful Shutdown]
    BuildStd --> Resilience[Rate Limit, Circuit Breaker,<br/>JWT Rotation]
    Done --> Tests[Testcontainers, Buf,<br/>Compose Smoke Tests]
    Tests --> SecurityGates[Trivy, SAST, Gitleaks,<br/>Audit & Policies]
    Resilience --> SecurityGates
    BuildStd --> Observability[Prometheus, OTel,<br/>JSON Logs, Grafana]
    SecurityGates --> IaC[Terraform IaC]
    Observability --> IaC
    IaC --> CD[Continuous Delivery & Rollback]
    CD --> Kubernetes[Future Kubernetes Decision]
```

## 12. Estimated remaining effort and timeline

Assuming focused work of ~8–12 engineering hours per week:

| Stage | Remaining active effort | Suggested calendar time |
|---|---:|---|
| Build cleanup, graceful shutdown, rate limit, circuit breaker, JWT rotation | 13–20h | 2 weeks |
| Standardized integration/contract/smoke tests + CI DevSecOps gates (Trivy, SAST, Gitleaks, audits) | 12–20h | 2 weeks |
| Full observability stack (Prometheus, OTel, JSON logs, Grafana/Loki) + gRPC TLS | 18–28h | 2–3 weeks |
| Cloud Deployment, Terraform IaC, and Continuous Delivery + rollback | 30–60h | 3–5 weeks |
| Kubernetes / Helm / Argo CD (future, optional) | 30–60h | 3–6 weeks, future |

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
- [x] Profile, expense, and gateway behavior has unit/slice/WebFlux/gRPC test coverage (24 tests).
- [x] Each deployable has Actuator liveness/readiness and metrics; domain services expose gRPC health.
- [x] Compose has named, health-checked services and persistent database volumes.
- [x] Database migrations are versioned with Flyway and validated by Hibernate.
- [ ] All module versions and POM metadata are unified (`1.0.0-SNAPSHOT`), and graceful shutdown is configured.
- [ ] Integration (Testcontainers), `.proto` compatibility (Buf), and CI Compose smoke tests pass.
- [ ] GitHub Actions enforces SAST (CodeQL/SonarQube/Qodana), Trivy (image/fs/deps), Gitleaks, and audit gates.
- [ ] API gateway enforces DoS rate limiting, Resilience4j circuit breakers, CORS/security headers, and prod Swagger lock-down.
- [ ] JWT signing supports zero-downtime key rotation.
- [ ] Public traffic uses TLS; internal gRPC uses HTTP/2 and TLS outside local development.
- [ ] Structured JSON logs, Prometheus metrics, and OpenTelemetry trace IDs connect gateway to downstream calls.
- [ ] Deployment has a tested rollback procedure; Kubernetes adoption is gated by written scale or operations evidence.

## 15. Testing and validation strategy

| Test level | Current state | Scope | Tools |
|---|---|---|---|
| **Unit** | **Done** (included in 24 tests) | JWT, password, profile, domain, validation, `BigDecimal` math, mappers | JUnit 5, Mockito, AssertJ |
| **Slice / WebFlux** | **Done** (`GatewayWebFluxTest`) | Gateway routing, JWT filter, exception mapping | Spring Boot `WebTestClient` |
| **gRPC In-Process** | **Done** (`ProfileGrpcServiceTest`, `ExpenseGrpcServiceTest`) | Server RPCs and gRPC exception interceptor | `grpc-inprocess`, Spring gRPC |
| **Integration** | **Remaining** | Real PostgreSQL + Flyway migrations + JPA queries | Testcontainers (`postgres:18-alpine`) + Failsafe (`*IT.java`) |
| **Contract** | **Remaining** | `.proto` breaking-change checks | `buf breaking` in CI |
| **Smoke** | **Remaining** | End-to-end Compose boot, health probes, register/login/category/tx/balance | Docker Compose + curl/HTTP/gRPC script in CI |
| **Resilience** | **Remaining** | Circuit breaker trip/recovery, rate-limit `429`, graceful shutdown drain | WireMock/toxiproxy/chaos checks + WebTestClient |
| **Container & Security** | **Remaining** | Non-root, CVE scan, SAST, secret scan, license audit | Trivy, CodeQL/SonarQube/Qodana, Gitleaks |

## 16. Security & resilience checklist

- [x] Remove fallback JWT and database credentials from production (`application-prod.yml`).
- [x] Use separate database users with least-privilege ownership (`entrypoint.sh`).
- [x] Store passwords with BCrypt.
- [x] Run containers as non-root (`appuser` in Alpine JRE 21).
- [ ] **Rotate JWT signing keys** (`kid` + multi-key verification / secret manager).
- [ ] **Add gateway rate limiting** (anti-DoS / brute-force protection) and request size limits.
- [ ] **Add Resilience4j circuit breakers** and **graceful shutdown** across all services.
- [ ] Add ownership check to `GET /api/v1/profiles/{email}` and enforce strong password policy.
- [ ] Protect/disable Swagger UI and `/v3/api-docs` outside development.
- [ ] Enforce security headers and CORS allowlists at `api-gateway`.
- [ ] Use TLS for public HTTPS and deployed internal gRPC.
- [ ] Wire **SAST** (CodeQL and SonarQube/Qodana) in GitHub Actions.
- [ ] Wire **Trivy** (primary container image scan, secondary repo/IaC misconfig scan, dependency CVE scan) and **Dependabot**.
- [ ] Wire **Gitleaks** secret detection, SBOM/provenance generation, and **audit checks** (security/JPA audit logs + CI dependency/license policy).
- [ ] Add `SECURITY.md`, branch protection rules, and vulnerability severity/exception policy.
- [ ] Use GitHub OIDC instead of stored cloud keys when cloud deployment begins.

## 17. Observability strategy

### Minimum baseline

- Spring Boot Actuator liveness/readiness (**Done**).
- Micrometer Prometheus endpoint (`/actuator/prometheus`) for JVM, HTTP, HikariCP, Resilience4j, Eureka, and gRPC metrics (**Remaining**).
- Structured JSON logs with timestamp, service, level, `traceId`, `spanId`, `requestId`, status, route/method, duration, and sanitized error context (**Remaining**).
- OpenTelemetry HTTP/gRPC trace propagation (**Remaining**).

### Useful dashboards & initial alerts

- Dashboards: gateway request rate/errors/latency, JVM heap/GC/threads, HikariCP pool saturation, gRPC status codes & latency, circuit breaker states, Eureka instance counts.
- Alerts: zero healthy instances, liveness/readiness failure > 5m, 5xx ratio breach, P95 latency SLO breach, DB pool saturation, Flyway migration failure.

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
- [ ] Build metadata (`1.0.0-SNAPSHOT`), graceful shutdown, DoS rate limiting, Resilience4j circuit breakers, and JWT rotation are implemented.
- [ ] SAST (CodeQL/SonarQube/Qodana), Trivy (image/fs/deps), Gitleaks secret detection, and audit/policy checks pass in CI.
- [ ] Observability baseline (Prometheus, OpenTelemetry tracing, structured JSON logs) is implemented.
- [ ] A small cloud deployment (Phase D/E) and tested rollback are demonstrated.
- [ ] Kubernetes (Phase H) is adopted only if written scale or operations evidence justifies it.
