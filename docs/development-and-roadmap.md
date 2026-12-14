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

1. **Java Version Alignment:**
   - Root [`pom.xml`](../pom.xml), [`api-gateway/pom.xml`](../api-gateway/pom.xml), and [`expense-service/pom.xml`](../expense-service/pom.xml) declare Java `21`.
   - [`grpc-contracts/pom.xml`](../grpc-contracts/pom.xml) configures `maven.compiler.source` and `maven.compiler.target` as `25`.
   - Ensure JDK 25 is active when building `grpc-contracts`, or align all modules to a single LTS JDK (e.g., Java 21 or 25).
2. **JJWT & Spring Cloud Version Consistency:**
   - Root `pom.xml` sets `jjwt.version=0.11.5`, while `api-gateway`, `profile-service`, and `expense-service` specify `<version>0.12.6</version>` only on `jjwt-impl` (leaving `jjwt-api` and `jjwt-jackson` on `0.11.5`). Aligning `jjwt.version` in root `pom.xml` to `0.12.6` (and removing per-module overrides) avoids mixed API/impl runtime issues.
   - Root `pom.xml` sets `spring-cloud.version=2025.0.3`, while `api-gateway` and `expense-service` declare `2025.1.2`.
3. **Eureka Server Setup:**
   - [`EurekaServiceApplication.java`](../eureka-service/src/main/java/com/krrish/expensetracker/eureka_service/EurekaServiceApplication.java) currently declares `package com.micro.eureka_service;` instead of `package com.krrish.expensetracker.eureka_service;` and needs `@EnableEurekaServer`.
   - [`eureka-service/src/main/resources/application.yml`](../eureka-service/src/main/resources/application.yml) uses `eureka.service-url.defaultZone` rather than `eureka.client.service-url.defaultZone`.
4. **Tests Removed in Early Commit:**
   - Commit `e4089a2` removed `spring-boot-starter-test` and `*ApplicationTests.java` across services; test dependencies and integration/unit tests can be re-introduced with test profiles or Testcontainers once services are implemented.

---

## Suggested Implementation Roadmap

1. **Fix Foundation & Build Alignment**
   - Fix `EurekaServiceApplication` package declaration and add `@EnableEurekaServer`.
   - Align Java version (`21` or `25`), `jjwt.version`, `spring-cloud.version`, and `grpc`/`protobuf` versions across parent and child POMs.
   - Run `./mvnw clean install` to generate and install `grpc-contracts` stubs into the local Maven repository.
2. **Wire gRPC Into Services**
   - Add `com.krrish.expensetracker:grpc-contracts` as a dependency in `profile-service`, `expense-service`, and `api-gateway`.
   - Add a gRPC Spring Boot integration (such as `spring-grpc` or `net.devh:grpc-spring-boot-starter` / `grpc-netty-shaded`) to run gRPC servers in `profile-service` and `expense-service` and gRPC clients in `api-gateway` (or inter-service callers).
3. **Implement `profile-service`**
   - Configure PostgreSQL datasource (`expense_tracker_profile_service`) and JPA properties.
   - Implement `ProfileEntity`, repository, password hashing, JWT generation/validation (`TokenInfo`), and `ProfileService` (`Register`, `Login`, `GetProfile`).
4. **Implement `expense-service`**
   - Configure PostgreSQL datasource (`expense_tracker_expense_service`) and JPA properties.
   - Implement `Category`, `Transaction`, and `Income` entities/repositories and `ExpenseService` RPCs (including filtered `ListTransactions` and `GetBalance` aggregation).
5. **Configure `api-gateway` & Security**
   - Add Eureka service discovery routing, REST-to-gRPC (or HTTP) facade/transcoding, and JWT authentication filters propagating authenticated user identity (`ownerEmail`) downstream.
6. **Add Tests & OpenAPI Docs**
   - Restore `spring-boot-starter-test` and add unit/integration tests covering gRPC services, JWT auth, and PostgreSQL persistence.
