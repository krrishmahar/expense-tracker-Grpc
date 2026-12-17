# Architecture & Modules

This document describes the intended microservices architecture of `expense-tracker-Grpc`, the Maven module structure, dependency management, and the exact current state of each module in the repository.

---

## System Topology

```mermaid
flowchart TB
    subgraph Edge["Edge Layer"]
        GW["api-gateway\nSpring Cloud Gateway (WebFlux)\nEureka Client + JJWT"]
    end

    subgraph Discovery["Service Discovery"]
        EUREKA["eureka-service\nNetflix Eureka Server\nPort 8761"]
    end

    subgraph Domain["Domain Services"]
        PROFILE["profile-service\nSpring Web + Security + JPA\nSwagger UI + JJWT"]
        EXPENSE["expense-service\nSpring Web + Security + JPA\nSwagger UI + JJWT"]
    end

    subgraph Contracts["Shared Contracts"]
        GRPC["grpc-contracts\nProtobuf + gRPC Java Stubs"]
    end

    subgraph Data["PostgreSQL (compose.yaml)"]
        PG_PROFILE[("expense_tracker_profile_service")]
        PG_EXPENSE[("expense_tracker_expense_service")]
    end

    GW -. "Discovery / Routing" .-> EUREKA
    PROFILE -. "Registers" .-> EUREKA
    EXPENSE -. "Registers" .-> EUREKA

    GW --> PROFILE
    GW --> EXPENSE

    GRPC -. "Contract dependency" .-> GW
    GRPC -. "Contract dependency" .-> PROFILE
    GRPC -. "Contract dependency" .-> EXPENSE

    PROFILE --> PG_PROFILE
    EXPENSE --> PG_EXPENSE
```

### Design Principles Reflected in the Codebase

1. **Contract-First gRPC Services (`grpc-contracts`)**:
   All service interfaces and domain payloads (`ProfileService` and `ExpenseService`) are defined in Protocol Buffers (`proto3`) inside a dedicated library module so producers and consumers share identical generated stubs and messages.
2. **Database-per-Service Isolation**:
   [`compose.yaml`](../compose.yaml) and [`entrypoint.sh`](../entrypoint.sh) provision separate PostgreSQL databases and dedicated database users for `profile-service` (`expense_tracker_profile_service`) and `expense-service` (`expense_tracker_expense_service`).
3. **Centralized Service Discovery**:
   `eureka-service` acts as the Netflix Eureka registry (`8761`), while `api-gateway`, `profile-service`, and `expense-service` include `spring-cloud-starter-netflix-eureka-client`.
4. **Stateless JWT Authentication**:
   `api-gateway`, `profile-service`, and `expense-service` all include `io.jsonwebtoken` (`jjwt-api`, `jjwt-impl`, `jjwt-jackson`), and `profile.proto` models `TokenInfo` (`token`, `issuedAt`, `expiredAt`) returned on `Register` and `Login`.

---

## Parent POM & Dependency Management

Defined in [`pom.xml`](../pom.xml):

- **Parent:** `org.springframework.boot:spring-boot-starter-parent:3.5.16`
- **Coordinates:** `com.krrish.expensetracker:expense-tracker-parent:1.0.0-SNAPSHOT` (`pom`)
- **Modules:** `eureka-service`, `api-gateway`, `profile-service`, `expense-service`, `grpc-contracts`
- **Properties:**
  - `java.version`: `21`
  - `spring-cloud.version`: `2025.0.3`
  - `spring-grpc.version`: `0.11.0`
  - `jjwt.version`: `0.12.6`
  - `springdoc.version`: `2.8.5`
  - `grpc.version`: `1.74.0`
  - `protobuf.version`: `4.31.1`
- **Managed BOMs & Dependencies:**
  - `org.springframework.cloud:spring-cloud-dependencies` (`${spring-cloud.version}`)
  - `org.springframework.grpc:spring-grpc-dependencies` (`${spring-grpc.version}`, managing gRPC `1.74.0` and Protobuf `4.31.1`)
  - `com.krrish.expensetracker:grpc-contracts` (`1.0.0-SNAPSHOT`)
  - `io.jsonwebtoken:jjwt-{api,impl,jackson}` (`${jjwt.version}`)
  - `org.springdoc:springdoc-openapi-starter-webmvc-ui` (`${springdoc.version}`)
- **Build Plugins & Extensions:**
  - `maven-compiler-plugin` (`3.14.1`) and `spring-boot-maven-plugin` in `<pluginManagement>`
  - `kr.motd.maven:os-maven-plugin:1.7.0` extension (populates `${os.detected.classifier}` for native `protoc` and `protoc-gen-grpc-java` binaries).

---

## Module Details

### 1. `eureka-service`

- **Path:** [`eureka-service/`](../eureka-service)
- **POM:** [`eureka-service/pom.xml`](../eureka-service/pom.xml) (`spring-cloud-starter-netflix-eureka-server`, `spring-boot-starter-actuator`, `spring-boot-maven-plugin`)
- **Entrypoint:** [`EurekaServiceApplication.java`](../eureka-service/src/main/java/com/krrish/expensetracker/eureka_service/EurekaServiceApplication.java) (`@SpringBootApplication` + `@EnableEurekaServer`)
- **Configuration:** [`eureka-service/src/main/resources/application.yml`](../eureka-service/src/main/resources/application.yml)
  - `server.port`: `${SERVER_PORT:8761}`
  - `spring.application.name`: `eureka-server`
  - `eureka.client.register-with-eureka`: `false`
  - `eureka.client.fetch-registry`: `false`
  - `eureka.client.service-url.defaultZone`: `${EUREKA_URL:http://localhost:8761/eureka/}`
  - `eureka.server.wait-time-in-ms-when-sync-empty`: `0`
  - Actuator probes (`health`, `info`, `metrics`, liveness/readiness)
  - Eureka logging levels set to `OFF`

### 2. `api-gateway`

- **Path:** [`api-gateway/`](../api-gateway)
- **POM:** [`api-gateway/pom.xml`](../api-gateway/pom.xml) (`0.0.1-SNAPSHOT`)
  - Dependencies: `spring-cloud-starter-gateway-server-webflux`, `spring-boot-starter-security`, `spring-boot-starter-validation`, `spring-boot-starter-actuator`, `spring-cloud-starter-netflix-eureka-client`, `springdoc-openapi-starter-webflux-ui`, `grpc-contracts`, `spring-grpc-client-spring-boot-starter`, `jjwt-{api,impl,jackson}`, `lombok`.
- **Entrypoint:** [`ApiGatewayApplication.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/ApiGatewayApplication.java) (`@ConfigurationPropertiesScan`)
- **Configuration:** [`api-gateway/src/main/resources/application.yml`](../api-gateway/src/main/resources/application.yml) & [`application-prod.yml`](../api-gateway/src/main/resources/application-prod.yml) (`server.port` `${SERVER_PORT:8080}`, `spring.grpc.client.channels.*`, Eureka registration, `app.jwt.secret`, Actuator probes)
- **Implemented Components:** `SecurityConfig` (`@EnableWebFluxSecurity`), `JwtAuthenticationWebFilter`, `JwtService`, `GrpcStubResolver` (Eureka `grpc-port` metadata, round-robin selection, 5s gRPC deadline, static fallback), `GatewayMapper`, `GatewayExceptionHandler`, `AuthController`, `CategoryGatewayController`, `TransactionGatewayController`, `IncomeGatewayController`, `BalanceGatewayController`, and `OpenApiConfig`.

### 3. `profile-service`

- **Path:** [`profile-service/`](../profile-service)
- **POM:** [`profile-service/pom.xml`](../profile-service/pom.xml)
  - Dependencies: `spring-boot-starter-web`, `spring-boot-starter-data-jpa`, `spring-boot-starter-security`, `spring-boot-starter-validation`, `spring-boot-starter-actuator`, `flyway-core`, `flyway-database-postgresql`, `spring-cloud-starter-netflix-eureka-client`, `grpc-contracts`, `spring-grpc-spring-boot-starter`, `spring-boot-devtools` (runtime, optional), `postgresql` (runtime), `jjwt-{api,impl,jackson}`, `springdoc-openapi-starter-webmvc-ui`, `lombok`.
- **Entrypoint:** [`ProfileServiceApplication.java`](../profile-service/src/main/java/com/krrish/expensetracker/profile_service/ProfileServiceApplication.java) (`@ConfigurationPropertiesScan`)
- **Configuration:** [`profile-service/src/main/resources/application.yml`](../profile-service/src/main/resources/application.yml) & [`application-prod.yml`](../profile-service/src/main/resources/application-prod.yml) (`server.port` `8081`, `spring.grpc.server.port` `9091`, Flyway `V1__init_profiles.sql`, `ddl-auto: validate`, Actuator probes, gRPC health, Eureka `grpc-port` metadata)
- **Implemented Components:** `ProfileEntity` (`profiles` table), `ProfileRepository`, `JwtService`, `JwtAuthenticationFilter`, `SecurityConfig` (`BCryptPasswordEncoder` + stateless JWT), `ProfileService`, `ProfileMapper`, `ProfileGrpcService` (`@GrpcService`), `ProfileController` (`/api/v1/profiles`), `ProfileGrpcExceptionHandler`, `GlobalRestExceptionHandler`, and `OpenApiConfig`.

### 4. `expense-service`

- **Path:** [`expense-service/`](../expense-service)
- **POM:** [`expense-service/pom.xml`](../expense-service/pom.xml) (`0.0.1-SNAPSHOT`)
  - Dependencies: `spring-boot-starter-data-jpa`, `spring-boot-starter-security`, `spring-boot-starter-validation`, `spring-boot-starter-web`, `spring-boot-starter-actuator`, `flyway-core`, `flyway-database-postgresql`, `spring-cloud-starter-netflix-eureka-client`, `grpc-contracts`, `spring-grpc-spring-boot-starter`, `postgresql` (runtime), `jjwt-{api,impl,jackson}`, `springdoc-openapi-starter-webmvc-ui`, `lombok`.
- **Entrypoint:** [`ExpenseServiceApplication.java`](../expense-service/src/main/java/com/krrish/expensetracker/expense_service/ExpenseServiceApplication.java) (`@ConfigurationPropertiesScan`)
- **Configuration:** [`expense-service/src/main/resources/application.yml`](../expense-service/src/main/resources/application.yml) & [`application-prod.yml`](../expense-service/src/main/resources/application-prod.yml) (`server.port` `8082`, `spring.grpc.server.port` `9092`, Flyway `V1__init_expense.sql`, `ddl-auto: validate`, Actuator probes, gRPC health, Eureka `grpc-port` metadata)
- **Implemented Components:** `CategoryEntity`, `TransactionEntity`, `IncomeEntity`, `EntryType`, `CategoryRepository`, `TransactionRepository`, `IncomeRepository`, `JwtService`, `JwtAuthenticationFilter`, `SecurityConfig`, `CategoryService`, `TransactionService`, `IncomeService`, `BalanceService`, `ExpenseMapper`, `ValidationUtils`, `ExpenseGrpcService` (`@GrpcService`), REST controllers (`/api/v1/categories`, `/api/v1/transactions`, `/api/v1/income`, `/api/v1/balance`), `ExpenseGrpcExceptionHandler`, `GlobalRestExceptionHandler`, and `OpenApiConfig`.

### 5. `grpc-contracts`

- **Path:** [`grpc-contracts/`](../grpc-contracts)
- **POM:** [`grpc-contracts/pom.xml`](../grpc-contracts/pom.xml)
  - Defines `.proto` files under `src/main/proto/` and compiles them into Java message classes and gRPC stubs via `protobuf-maven-plugin:0.6.1`.
  - See [gRPC Contracts](grpc-contracts.md) for the complete schema reference.

---

## Current Status & Remaining Work

Phases 1–6 (foundation alignment, `profile-service`, `expense-service`, `api-gateway` REST-to-gRPC facade, 24 automated JUnit tests, Flyway migrations, Actuator probes, non-root Dockerfiles, full-stack Compose, `.env` hardening, baseline GitHub Actions CI, and `qodana.yaml`) are complete and verified. Remaining DevSecOps, resilience, standardized integration/smoke testing, observability, CD/IaC, and optional Kubernetes phases are tracked in [PLAN.md](PLAN.md).
- **PostgreSQL Host Port Conflict Note:** When running [`compose.yaml`](../compose.yaml), host port `5432` must be free (stop any existing local/Docker PostgreSQL on `5432` or adjust the host port mapping).
