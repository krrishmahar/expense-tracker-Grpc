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

---

## Build & Tooling Notes

1. **Phase 1 Alignment Completed:**
   - All modules compile under **Java 21** (`${java.version}`).
   - Root [`pom.xml`](../pom.xml) imports `spring-grpc-dependencies:0.11.0` (aligning gRPC `1.74.0` and Protobuf `4.31.1`) and unifies `jjwt.version` at `0.12.6` and `spring-cloud.version` at `2025.0.3`.
   - `grpc-contracts` is wired into `api-gateway` (`spring-grpc-client-spring-boot-starter`), `profile-service` (`spring-grpc-spring-boot-starter`), and `expense-service` (`spring-grpc-spring-boot-starter`).
   - [`EurekaServiceApplication.java`](../eureka-service/src/main/java/com/krrish/expensetracker/eureka_service/EurekaServiceApplication.java) declares `package com.krrish.expensetracker.eureka_service;` with `@EnableEurekaServer`, [`eureka-service/pom.xml`](../eureka-service/pom.xml) includes `spring-boot-maven-plugin`, and [`eureka-service/src/main/resources/application.yml`](../eureka-service/src/main/resources/application.yml) uses `eureka.client.service-url.defaultZone`.
2. **Test Suites Restored (Phase 5):**
   - `spring-boot-starter-test`, `spring-security-test`, `reactor-test`, and `grpc-inprocess` (`test` scope) are configured across `api-gateway`, `profile-service`, and `expense-service`, running 24 automated JUnit 5 tests via `./mvnw test`.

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
7. **Remaining & Future Phases (see [PLAN.md](PLAN.md))**
   - **Immediate hardening & CI gates:** POM version/metadata cleanup, graceful shutdown, gateway rate limiting & circuit breaker, JWT key rotation, standardized Testcontainers integration / Buf contract / Compose smoke tests, SAST (CodeQL/SonarQube/Qodana in CI), Trivy container/filesystem/deps scanning, Gitleaks secret detection, Dependabot, and security/audit policies.
   - **Operational & cloud stages:** Full observability stack (Prometheus/Grafana/OpenTelemetry/Loki), Terraform IaC, continuous delivery & rollback, and optional Kubernetes/Helm.
