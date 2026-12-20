# Development History & Roadmap

This document summarizes how the repository was built (from Git commit history), notes current build/configuration nuances, and tracks completed milestones alongside remaining DevSecOps and operational work.

---

## Git Commit Timeline

| Commit | Date | Summary |
| :--- | :--- | :--- |
| `c04b1bd` | 2026-07-29 | Initial commit adding the Apache 2.0 [`LICENSE`](../LICENSE). |
| `2137333` | 2026-07-29 | Initial Maven multi-module setup (`mvnw`, `.gitignore`, root [`pom.xml`](../pom.xml)) with four Spring Boot services: `eureka-service`, `api-gateway`, `profile-service`, and `expense-service`. |
| `e4089a2` | 2026-07-29 | Removed `spring-boot-starter-test` / `spring-security-test` and generated `*ApplicationTests.java` files ("due to spring boot not taking application property in test folder"); switched `eureka-service` configuration to [`application.yml`](../eureka-service/src/main/resources/application.yml); configured `maven-compiler-plugin` with Lombok annotation processing and pinned `jjwt-impl` to `0.12.6` in service POMs. |
| `a858ca4` | 2026-08-02 | Added Docker Compose PostgreSQL setup ([`compose.yaml`](../compose.yaml) and [`entrypoint.sh`](../entrypoint.sh)) for multi-database initialization. |
| `6bc052f` | 2026-08-02 | Updated `compose.yaml` volume mount from `/var/lib/postgresql/data` to `/var/lib/postgresql` for PostgreSQL 18 `pg_cluster` compatibility, plus minor cleanup in `entrypoint.sh`. |
| `7f5cbc9` | 2026-08-03 | Added initial `grpc-java` module configured for Java 25, `os-maven-plugin`, and `protobuf-maven-plugin`, starting with standard gRPC example `.proto` files (`echo`, `hello_streaming`, `helloworld`, `route_guide`). |
| `a67d22f` | 2026-08-04 | Renamed `grpc-java` to `grpc-contracts`, removed the example `.proto` and JSON files, retained `grpc-protobuf` / `grpc-stub` dependencies without test dependencies, and moved `grpc-bom` (`1.81.0`) and `os-maven-plugin` (`1.7.0`) into root `pom.xml`. |
| `35a640b` | 2026-08-04 | Removed placeholder `Main.java` and authored the domain `.proto` contracts (`profile.proto`, `expense.proto`, `crud/category.proto`, `crud/transaction.proto`, `crud/income.proto`, `crud/balance.proto`). |
| `1eeacf1` | 2026-12-15 | Added `README.md`, initial `docs/` architecture & gRPC contract documentation, and executable permissions on `mvnw`/`entrypoint.sh`. |
| `4f95a0e` | 2026-12-15 | Phase 1: Aligned all module POMs to Java 21, wired `spring-grpc-dependencies:0.11.0`, and fixed `eureka-service`. |
| `b143018` | 2026-12-15 | Phase 2: Implemented `profile-service` (JPA, BCrypt + JWT security, gRPC `ProfileService`, and REST API). |
| `e975b20` | 2026-12-15 | Reviewed and fixed `expense-service` foundation and aligned `.proto` monetary/ownership types. |
| `252f7ee` | 2026-12-15 | Phase 3: Completed `expense-service` (14 gRPC RPCs, 4 REST controllers, `BigDecimal` math, `JOIN FETCH`). |
| `052be23` | 2026-12-15 | Phases 4–5: Completed `api-gateway` REST-to-gRPC facade and added 24 JUnit 5 tests across gateway, profile, and expense services. |
| `8158834` | 2026-12-17 | Phase 6: Added Flyway migrations (`V1`), Actuator health/metrics, non-root Dockerfiles, full-stack `compose.yaml`, `application-prod.yml`, `.env.example`, `.github/workflows/ci.yml`, and `docs/walkthrough.md`. |
| `10894d4` | 2026-12-17 | Added JetBrains Qodana static analysis configuration ([`qodana.yaml`](../qodana.yaml)). |
| `2616ab3` | 2026-12-17 | Updated `docs/` and `PLAN.md` to match system state, tests, and DevSecOps roadmap. |
| `310104f` | 2026-12-18 | Standardized Maven build (`.mvn/maven.config`, unified `1.0.0-SNAPSHOT`), graceful shutdown (`30s`), and gRPC channel drain. |
| `c320345` | 2026-12-18 | Enforced `GET /api/v1/profiles/{email}` ownership (`403`) and disabled Swagger UI in `prod`. |
| `7b12f54` | 2026-12-18 | Added Testcontainers PostgreSQL 18 integration tests via `maven-failsafe-plugin`. |
| `ffda419` | 2026-12-18 | Hardened containers with `exec java`, `@sha256` pinned digests, `stop_grace_period: 45s`, and `redis:7-alpine`. |
| `60b508c` | 2026-12-18 | Split active Step 3 roadmap into [`PLAN.md`](PLAN.md) and deferred tracks into [`FUTURE_PLAN.md`](FUTURE_PLAN.md). |
| `454c78d` | 2026-12-18 | Added distributed Redis rate limiting with atomic Lua Token Bucket and Gateway WebFilter. |
| `7a042ef` | 2026-12-18 | Added Resilience4j circuit breaker, timeout, retry, and bulkhead for gRPC calls. |
| `9472e36` | 2026-12-18 | Marked Step 3 (Rate Limiting & Resilience4j) complete in `PLAN.md`. |
| `8cb83e2` | 2026-12-20 | Added Buf proto breaking-change check (`buf.yaml`), Compose smoke test script, and split CI jobs. |
| `604c875` | 2026-12-20 | Added zero-downtime JWT key rotation with `kid` headers and keyring verification. |
| `57ed487` | 2026-12-20 | Added EdDSA JWKS with caching/refetch throttling, E2E/smoke/contract tests, and perf suite. |
| `660ea5c` | 2026-12-20 | Added Trivy, Dependabot, and Gitleaks CI scans with `.pre-commit-config.yaml`. |
| `d22188e` | 2026-12-20 | Added 4-tier Redis rate limiting, Flyway `V2` DB indexes, Prometheus/Grafana overlay, and k6 suite. |
| `463a7fd` | 2026-12-20 | Fixed security, CodeQL, and SonarQube CI workflows; bumped `trivy-action` to `v0.36.0`. |
| `8ed679a` | 2026-12-20 | Patched Trivy CVEs (`tomcat`, `netty`, `jackson-bom`, `postgresql`, `freemarker`, `commons-lang3`, `log4j2`, `bouncycastle`, `httpcore5`, `httpclient5`), bumped `jjwt` (`0.13.0`) & GitHub Actions, and fixed CI checks. |
| `e0f96fe` | 2026-12-20 | Fixed Guava `CVE-2026-102554` (`33.7.2-jre`), added documented [`.trivyignore`](../.trivyignore) for unreachable Spring `6.2.19` CVEs (`exp:2027-06-30`), passed CI/Security/CodeQL, and pushed all 4 scanned images to Docker Hub (`krrishmahar/<service>:{e0f96fe,latest}`). |

---

## Build & Tooling Notes

1. **Phase 1 Alignment Completed:**
   - All modules compile under **Java 21** (`${java.version}`).
   - Root [`pom.xml`](../pom.xml) imports `spring-grpc-dependencies:0.11.0` (aligning gRPC `1.74.0` and Protobuf `4.31.1`), unifies `jjwt.version` at `0.13.0` and `spring-cloud.version` at `2025.0.3`, and pins Trivy security overrides (`guava:33.7.2-jre`, `tomcat:10.1.59`, `netty:4.1.137.Final`, `jackson-bom:2.21.7`, `postgresql:42.7.12`, `bouncycastle:1.85`, `httpcore5:5.4.3`, `httpclient5:5.6.3`, `commons-lang3:3.18.0`, `log4j2:2.25.5`, `freemarker:2.3.35`).
   - `grpc-contracts` is wired into `api-gateway` (`spring-grpc-client-spring-boot-starter`), `profile-service` (`spring-grpc-spring-boot-starter`), and `expense-service` (`spring-grpc-spring-boot-starter`).
   - [`EurekaServiceApplication.java`](../eureka-service/src/main/java/com/krrish/expensetracker/eureka_service/EurekaServiceApplication.java) declares `package com.krrish.expensetracker.eureka_service;` with `@EnableEurekaServer`, [`eureka-service/pom.xml`](../eureka-service/pom.xml) includes `spring-boot-maven-plugin`, and [`eureka-service/src/main/resources/application.yml`](../eureka-service/src/main/resources/application.yml) uses `eureka.client.service-url.defaultZone`.
2. **Test Suites (Unit, Slice, Contract, E2E, Smoke, Perf & Testcontainers ITs):**
   - `68` Surefire tests (`api-gateway`: 36, `profile-service`: 15, `expense-service`: 12, `grpc-contracts`: 5) and `5` Failsafe Testcontainers ITs (`Postgres 18` + `Redis 7`) run via `./mvnw -B verify`.

---

## Implementation Roadmap

1. **Phase 1: Align Build & Start Infra (Done)**
   - Java 21 + BOM alignment, Eureka server fixes, `grpc-contracts` + `spring-grpc` wiring, `./mvnw clean install` verified, and `eureka-service` verified on `:8761`. *(Note: `compose.yaml` Postgres container requires host port `5432` to be available.)*
2. **Phase 2: Implement `profile-service` (Done)**
   - Configured PostgreSQL datasource (`expense_tracker_profile_service`), JPA (`hibernate.ddl-auto: update`), HTTP `:8081`, gRPC `:9091`, Eureka client, and `app.jwt.*` in [`application.yml`](../profile-service/src/main/resources/application.yml).
   - Implemented `ProfileEntity`, `ProfileRepository`, `JwtService`, `JwtAuthenticationFilter`, `SecurityConfig`, `ProfileService`, `ProfileMapper`, `ProfileGrpcService` (`Register`, `Login`, `GetProfile`), `ProfileController` (`/api/v1/profiles`), and HTTP/gRPC exception handlers.
3. **Phase 3: Implement `expense-service` (Done)**
   - Configured PostgreSQL datasource (`expense_tracker_expense_service`), JPA (`hibernate.ddl-auto: update`), HTTP `:8082`, gRPC `:9092`, Eureka client, and `app.jwt.secret` in [`application.yml`](../expense-service/src/main/resources/application.yml); upgraded `springdoc.version` to `2.8.5` in root [`pom.xml`](../pom.xml) for Spring Boot `3.5.16` compatibility.
   - Updated `crud/income.proto`, `crud/balance.proto` (`string` monetary fields), and `crud/category.proto`/`crud/transaction.proto` (`ownerEmail` on get/delete requests).
   - Implemented `CategoryEntity`, `TransactionEntity`, `IncomeEntity`, repositories (with `JOIN FETCH t.category`), stateless JWT validation, `CategoryService`, `TransactionService`, `IncomeService`, `BalanceService`, `ExpenseMapper`, `ExpenseGrpcService` (all 14 RPCs), and REST controllers (`/api/v1/categories`, `/api/v1/transactions`, `/api/v1/income`, `/api/v1/balance`).
4. **Phase 4: Configure `api-gateway` & Security (Done)**
   - Configured reactive WebFlux security (`SecurityConfig`, `JwtAuthenticationWebFilter`, `JwtService`) on port `8080` in [`application.yml`](../api-gateway/src/main/resources/application.yml), plus `springdoc-openapi-starter-webflux-ui`.
   - Implemented `GrpcStubResolver` (discovering `PROFILE-SERVICE` and `EXPENSE-SERVICE` gRPC ports via Eureka `grpc-port` metadata with static fallback), `GatewayMapper` (`Schedulers.boundedElastic()`), `GatewayExceptionHandler`, and all 5 REST-to-gRPC controllers (`/api/v1/auth/*`, `/api/v1/profiles/me`, `/api/v1/categories`, `/api/v1/transactions`, `/api/v1/income`, `/api/v1/balance`).
5. **Phase 5: Automated Tests & E2E Verification (Done)**
   - Added 24 automated JUnit 5 tests (`api-gateway`: 6, `profile-service`: 9, `expense-service`: 9) covering JWT parsing/issuance, domain validation, high-precision `BigDecimal` balance math, in-process gRPC servers/exception handlers, and reactive WebFlux security/routing.
   - Verified full 4-service E2E flow (`eureka-service` + `profile-service` + `expense-service` + `api-gateway` + `postgres-db`) through `http://localhost:8080`.
6. **Phase 6: Production Hardening & Deployment (Done)**
   - Added [`.env.example`](../.env.example) (tracked) and `.env` (gitignored, generated with `openssl rand -hex 64` for `JWT_SECRET`), plus `application-prod.yml` in `api-gateway`, `profile-service`, and `expense-service` with no fallback secret defaults.
   - Added **Flyway** (`V1__init_profiles.sql`, `V1__init_expense.sql`) with `ddl-auto: validate` and updated [`entrypoint.sh`](../entrypoint.sh) for password-bearing per-service DB owners.
   - Added **Spring Boot Actuator** (`/actuator/health/liveness`, `/actuator/health/readiness`, `/actuator/info`, `/actuator/metrics`) across all 4 services and enabled gRPC health checks.
   - Added multi-stage non-root `Dockerfile`s, [`.dockerignore`](../.dockerignore), full-stack [`compose.yaml`](../compose.yaml), [`.github/workflows/ci.yml`](../.github/workflows/ci.yml), and [`qodana.yaml`](../qodana.yaml).
7. **Phases A–C, Step 3 & Core Phase G (Done on `e0f96fe`)**
   - Build standardization, graceful shutdown, ownership `403` check, Swagger `prod` lock-down, Testcontainers PostgreSQL/Redis ITs, `@sha256`-pinned containers with `exec java` & `stop_grace_period: 45s`, 4-tier Redis Token Bucket rate limiting, Resilience4j, EdDSA JWKS key rotation, Flyway `V2` indexes, Prometheus/Grafana overlay + k6 suite, Buf proto check, Compose smoke test, Gitleaks, CodeQL, Dependabot, Trivy (with Guava `33.7.2-jre` fix & `.trivyignore`), and Docker Hub publication (`krrishmahar/<service>:{e0f96fe,latest}`).
8. **Remaining & Future Phases (see [PLAN.md](PLAN.md) & [FUTURE_PLAN.md](FUTURE_PLAN.md))**
   - **Immediate:** Disable Automatic Analysis in SonarCloud UI so `.github/workflows/sonarqube.yml` passes, add CORS/security headers/body size caps, gRPC TLS outside local Compose, security/JPA audit logging, `SECURITY.md` / branch protection, and plan the Spring Boot 4.x migration before `.trivyignore` expires (`2027-06-30`).
   - **Future tracks:** OpenTelemetry tracing, Loki JSON logs, Alertmanager, Terraform IaC, automated CD/rollback, Kubernetes networking, and Envoy/Istio service mesh.
