# Development History & Roadmap

This document summarizes how the repository was built (from Git commit history), notes current build/configuration nuances, and outlines the remaining work to make the services functional.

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

---

## Build & Tooling Notes

1. **Phase 1 Alignment Completed:**
   - All modules compile under **Java 21** (`${java.version}`).
   - Root [`pom.xml`](../pom.xml) imports `spring-grpc-dependencies:0.11.0` (aligning gRPC `1.74.0` and Protobuf `4.31.1`) and unifies `jjwt.version` at `0.12.6` and `spring-cloud.version` at `2025.0.3`.
   - `grpc-contracts` is wired into `api-gateway` (`spring-grpc-client-spring-boot-starter`), `profile-service` (`spring-grpc-spring-boot-starter`), and `expense-service` (`spring-grpc-spring-boot-starter`).
   - [`EurekaServiceApplication.java`](../eureka-service/src/main/java/com/krrish/expensetracker/eureka_service/EurekaServiceApplication.java) declares `package com.krrish.expensetracker.eureka_service;` with `@EnableEurekaServer`, [`eureka-service/pom.xml`](../eureka-service/pom.xml) includes `spring-boot-maven-plugin`, and [`eureka-service/src/main/resources/application.yml`](../eureka-service/src/main/resources/application.yml) uses `eureka.client.service-url.defaultZone`.
2. **Tests Removed in Early Commit:**
   - Commit `e4089a2` removed `spring-boot-starter-test` and `*ApplicationTests.java` across services; test dependencies and integration/unit tests can be re-introduced in Phase 5.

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
4. **Phase 4: Configure `api-gateway` & Security**
   - Add Eureka service discovery routing, REST-to-gRPC facade/transcoding, and JWT authentication filters propagating authenticated user identity (`ownerEmail`) downstream.
5. **Phase 5: Add Tests & OpenAPI Docs**
   - Restore `spring-boot-starter-test` and add unit/integration tests covering gRPC services, JWT auth, and PostgreSQL persistence.
