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

    GRPC -. "Contract dependency (planned)" .-> GW
    GRPC -. "Contract dependency (planned)" .-> PROFILE
    GRPC -. "Contract dependency (planned)" .-> EXPENSE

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
  - `jjwt.version`: `0.11.5`
  - `springdoc.version`: `2.6.0`
  - `grpc.version`: `1.81.0`
- **Managed BOMs & Dependencies:**
  - `org.springframework.cloud:spring-cloud-dependencies` (`${spring-cloud.version}`)
  - `io.grpc:grpc-bom` (`${grpc.version}`)
  - `io.jsonwebtoken:jjwt-{api,impl,jackson}` (`${jjwt.version}`)
  - `org.springdoc:springdoc-openapi-starter-webmvc-ui` (`${springdoc.version}`)
  - `org.apache.maven.plugins:maven-compiler-plugin` (`3.14.1`)
- **Build Extension:** `kr.motd.maven:os-maven-plugin:1.7.0` (populates `${os.detected.classifier}` for native `protoc` and `protoc-gen-grpc-java` binaries).

---

## Module Details

### 1. `eureka-service`

- **Path:** [`eureka-service/`](../eureka-service)
- **POM:** [`eureka-service/pom.xml`](../eureka-service/pom.xml) (`spring-cloud-starter-netflix-eureka-server`)
- **Entrypoint:** [`EurekaServiceApplication.java`](../eureka-service/src/main/java/com/krrish/expensetracker/eureka_service/EurekaServiceApplication.java)
- **Configuration:** [`eureka-service/src/main/resources/application.yml`](../eureka-service/src/main/resources/application.yml)
  - `server.port`: `8761`
  - `spring.application.name`: `eureka-server`
  - `eureka.client.register-with-eureka`: `false`
  - `eureka.client.fetch-registry`: `false`
  - `eureka.server.wait-time-in-ms-when-sync-empty`: `0`
  - `eureka.service-url.defaultZone`: `http://localhost:8761/eureka/`
  - Eureka logging levels set to `OFF`

### 2. `api-gateway`

- **Path:** [`api-gateway/`](../api-gateway)
- **POM:** [`api-gateway/pom.xml`](../api-gateway/pom.xml) (`0.0.1-SNAPSHOT`)
  - Overrides `java.version` to `21` and `spring-cloud.version` to `2025.1.2`.
  - Dependencies: `spring-cloud-starter-gateway-server-webflux`, `spring-cloud-starter-netflix-eureka-client`, `jjwt-api`, `jjwt-impl:0.12.6`, `jjwt-jackson`, `lombok`.
- **Entrypoint:** [`ApiGatewayApplication.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/ApiGatewayApplication.java)
- **Configuration:** [`api-gateway/src/main/resources/application.properties`](../api-gateway/src/main/resources/application.properties) (`spring.application.name=api-gateway`)

### 3. `profile-service`

- **Path:** [`profile-service/`](../profile-service)
- **POM:** [`profile-service/pom.xml`](../profile-service/pom.xml)
  - Dependencies: `spring-boot-starter-web`, `spring-boot-starter-data-jpa`, `spring-boot-starter-security`, `spring-boot-starter-validation`, `spring-cloud-starter-netflix-eureka-client`, `spring-boot-devtools` (runtime, optional), `postgresql` (runtime), `jjwt-api`, `jjwt-impl:0.12.6`, `jjwt-jackson`, `springdoc-openapi-starter-webmvc-ui`, `lombok`.
- **Entrypoint:** [`ProfileServiceApplication.java`](../profile-service/src/main/java/com/krrish/expensetracker/profile_service/ProfileServiceApplication.java)
- **Configuration:** [`profile-service/src/main/resources/application.properties`](../profile-service/src/main/resources/application.properties) (`spring.application.name=profile-service`)

### 4. `expense-service`

- **Path:** [`expense-service/`](../expense-service)
- **POM:** [`expense-service/pom.xml`](../expense-service/pom.xml) (`0.0.1-SNAPSHOT`)
  - Overrides `java.version` to `21` and `spring-cloud.version` to `2025.1.2`.
  - Dependencies: `spring-boot-starter-data-jpa`, `spring-boot-starter-security`, `spring-boot-starter-validation`, `spring-boot-starter-web`, `spring-cloud-starter-netflix-eureka-client`, `postgresql`, `jjwt-api`, `jjwt-impl:0.12.6`, `jjwt-jackson`, `springdoc-openapi-starter-webmvc-ui`, `lombok`.
- **Entrypoint:** [`ExpenseServiceApplication.java`](../expense-service/src/main/java/com/krrish/expensetracker/expense_service/ExpenseServiceApplication.java)
- **Configuration:** [`expense-service/src/main/resources/application.properties`](../expense-service/src/main/resources/application.properties) (`spring.application.name=expense-service`)

### 5. `grpc-contracts`

- **Path:** [`grpc-contracts/`](../grpc-contracts)
- **POM:** [`grpc-contracts/pom.xml`](../grpc-contracts/pom.xml)
  - Defines `.proto` files under `src/main/proto/` and compiles them into Java message classes and gRPC stubs via `protobuf-maven-plugin:0.6.1`.
  - See [gRPC Contracts](grpc-contracts.md) for the complete schema reference.

---

## Observed Configuration Notes

Inspecting the repository reveals several items that will need attention as development progresses:

1. **Missing `@EnableEurekaServer` & Package Mismatch in `eureka-service`**:
   [`EurekaServiceApplication.java`](../eureka-service/src/main/java/com/krrish/expensetracker/eureka_service/EurekaServiceApplication.java) is located under `com/krrish/expensetracker/eureka_service/`, but line 1 declares `package com.micro.eureka_service;` and lacks `@EnableEurekaServer`.
2. **Eureka Client URL Key in `eureka-service/application.yml`**:
   Line 14 sets `eureka.service-url.defaultZone` instead of the standard Spring Cloud Netflix property `eureka.client.service-url.defaultZone`.
3. **Unwired `grpc-contracts` Dependency**:
   `grpc-contracts` is part of the parent `<modules>` list, but is not yet listed in `<dependencies>` of `api-gateway`, `profile-service`, or `expense-service`.
4. **Java & Dependency Version Skew Across POMs**:
   - `grpc-contracts/pom.xml` targets Java `25`, whereas root `pom.xml`, `api-gateway/pom.xml`, and `expense-service/pom.xml` specify Java `21`.
   - `jjwt-impl` is pinned to `0.12.6` in `api-gateway`, `profile-service`, and `expense-service`, while root `pom.xml` manages `jjwt-api` and `jjwt-jackson` at `0.11.5`.
   - `spring-cloud.version` is `2025.0.3` in root `pom.xml`, while `api-gateway/pom.xml` and `expense-service/pom.xml` declare `2025.1.2` locally (note that `dependencyManagement` in the parent POM resolves `spring-cloud-dependencies` using the parent's `2025.0.3`).
   - `grpc-contracts/pom.xml` specifies `grpc.version` = `1.82.0`, `protobuf.version` / `protoc.version` = `3.25.9`, `protocArtifact` = `3.25.8`, and `protoc-gen-grpc-java` = `1.83.1`.
5. **Service Implementations Pending**:
   No controllers, gRPC server/client beans, JPA entities/repositories, Spring Security configurations, `application.properties` datasource URLs, or Gateway routes exist yet.
