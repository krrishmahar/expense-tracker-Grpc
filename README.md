# Expense Tracker (gRPC Microservices)

A multi-module Spring Boot and Spring Cloud microservices backend for tracking personal income, expenses, categories, and net balances, built around shared **gRPC / Protocol Buffers** contracts (`grpc-contracts`), **Netflix Eureka** service discovery, **Spring Cloud Gateway (WebFlux)**, and **PostgreSQL**.

> [!NOTE]
> **Project Status:** **Phases 1–6 are complete.** All services (`eureka-service`, `profile-service`, `expense-service`, `api-gateway`), `grpc-contracts`, 24 automated JUnit tests, Flyway schema migrations, Actuator health/metrics, multi-stage non-root Dockerfiles, full-stack `compose.yaml`, `.env` configuration, and GitHub Actions CI are implemented and verified end-to-end.

---

## Architecture Overview

```mermaid
flowchart LR
    Client["Client (HTTP / REST)"] --> Gateway["api-gateway\n(Spring Cloud Gateway WebFlux)"]
    Gateway -. "Service Discovery" .-> Eureka["eureka-service\n(Netflix Eureka Server :8761)"]
    Profile["profile-service\n(Auth & User Profiles)"] -. "Registers" .-> Eureka
    Expense["expense-service\n(Categories, Transactions, Income, Balance)"] -. "Registers" .-> Eureka
    Gateway -- "gRPC (HTTP/2)" --> Profile
    Gateway -- "gRPC (HTTP/2)" --> Expense
    Contracts["grpc-contracts\n(Protobuf & gRPC Stubs)"] -. "Shared Contracts" .-> Profile
    Contracts -. "Shared Contracts" .-> Expense
    Contracts -. "Shared Contracts" .-> Gateway
    Profile --> DB1[("PostgreSQL\nexpense_tracker_profile_service")]
    Expense --> DB2[("PostgreSQL\nexpense_tracker_expense_service")]
```

---

## Repository Modules

| Module | Artifact ID | Role | Key Dependencies Configured | Current State |
| :--- | :--- | :--- | :--- | :--- |
| Root | `expense-tracker-parent` | Parent POM, BOMs (`spring-cloud-dependencies`, `spring-grpc-dependencies`), shared properties | Spring Boot `3.5.16`, Spring Cloud `2025.0.3`, Spring gRPC `0.11.0` (`grpc 1.74.0`, `protobuf 4.31.1`), `jjwt 0.12.6` | Configured |
| [`eureka-service`](eureka-service/pom.xml) | `eureka-service` | Service registry (`eureka-server` on port `8761`) | `spring-cloud-starter-netflix-eureka-server`, `spring-boot-maven-plugin` | Runnable (`@EnableEurekaServer` verified on `:8761`) |
| [`api-gateway`](api-gateway/pom.xml) | `api-gateway` | Reactive REST-to-gRPC gateway facade & JWT edge verification | `spring-cloud-starter-gateway-server-webflux`, Security, Validation, Eureka client, `spring-grpc-client-spring-boot-starter`, `grpc-contracts`, `jjwt`, Springdoc OpenAPI, Lombok | Implemented (HTTP `:8080` -> gRPC via Eureka `grpc-port`, E2E verified) |
| [`profile-service`](profile-service/pom.xml) | `profile-service` | User registration, login, JWT issuance, profile lookup | Web, Data JPA, Security, Validation, Eureka client, `spring-grpc-spring-boot-starter`, `grpc-contracts`, PostgreSQL, `jjwt`, Springdoc OpenAPI, Lombok | Implemented (`ProfileService` gRPC `:9091` + REST `:8081`, verified against Postgres) |
| [`expense-service`](expense-service/pom.xml) | `expense-service` | Categories, transactions, income tracking, balance calculation | Web, Data JPA, Security, Validation, Eureka client, `spring-grpc-spring-boot-starter`, `grpc-contracts`, PostgreSQL, `jjwt`, Springdoc OpenAPI, Lombok | Implemented (`ExpenseService` gRPC `:9092` + REST `:8082`, verified against Postgres) |
| [`grpc-contracts`](grpc-contracts/pom.xml) | `grpc-contracts` | Shared `.proto` contracts and generated gRPC/Protobuf Java stubs | `grpc-protobuf`, `grpc-stub`, `protobuf-java-util`, `protobuf-maven-plugin` | Compiled & installed (`ProfileService` & `ExpenseService` stubs) |

---

## gRPC Contracts Summary

All service contracts live under [`grpc-contracts/src/main/proto/`](grpc-contracts/src/main/proto):

- **`ProfileService`** ([`profile.proto`](grpc-contracts/src/main/proto/profile.proto)): `Register`, `Login`, `GetProfile`
- **`ExpenseService`** ([`expense.proto`](grpc-contracts/src/main/proto/expense.proto)):
  - **Categories** ([`crud/category.proto`](grpc-contracts/src/main/proto/crud/category.proto)): `CreateCategory`, `GetCategory`, `ListCategories`, `UpdateCategory`, `DeleteCategory`
  - **Transactions** ([`crud/transaction.proto`](grpc-contracts/src/main/proto/crud/transaction.proto)): `CreateTransaction`, `GetTransaction`, `ListTransactions`, `UpdateTransaction`, `DeleteTransaction`
  - **Income** ([`crud/income.proto`](grpc-contracts/src/main/proto/crud/income.proto)): `GetIncome`, `SetIncome`, `AddIncome`
  - **Balance** ([`crud/balance.proto`](grpc-contracts/src/main/proto/crud/balance.proto)): `GetBalance`

See [gRPC Contracts Documentation](docs/grpc-contracts.md) for every RPC signature, message field, and Java package mapping.

---

## Prerequisites

- **Java:** **Java 21** across all modules (`<java.version>21</java.version>`).
- **Maven:** Included via the Maven Wrapper (`./mvnw` / `mvnw.cmd`, configured for Maven `3.9.16`).
- **Docker & Docker Compose:** Required to run the PostgreSQL container defined in [`compose.yaml`](compose.yaml).

---

## Quick Start

### 1. Create `.env` Secrets

Copy [`.env.example`](.env.example) to `.env` and generate strong secrets (never commit `.env`):

```bash
cp .env.example .env
openssl rand -hex 64   # paste into JWT_SECRET
openssl rand -hex 24   # generate POSTGRES_PASSWORD, PROFILE_DB_PASSWORD, EXPENSE_DB_PASSWORD
```

### 2. Start the Full Stack with Docker Compose

[`compose.yaml`](compose.yaml) builds all 4 Spring Boot services (`eclipse-temurin:21-jre-alpine`, non-root `appuser`) and starts `postgres:18-alpine` (`postgres-db`), `eureka-service`, `profile-service`, `expense-service`, and `api-gateway` with health checks and Flyway migrations:

```bash
docker compose up -d --build
docker compose ps
```

See [Database & Docker Documentation](docs/database-and-docker.md) for least-privilege DB provisioning, health endpoints, and reset commands.

### 3. Build & Test Locally with Maven Wrapper

```bash
./mvnw clean verify
```

### 3. API Gateway Endpoints (`http://localhost:8080`)

| Area | Endpoints | Auth |
| :--- | :--- | :--- |
| Auth & Profile | `POST /api/v1/auth/register`, `POST /api/v1/auth/login`, `GET /api/v1/profiles/me` | Public (`register`/`login`), Bearer JWT (`/me`) |
| Categories | `POST /api/v1/categories`, `GET /api/v1/categories`, `GET /api/v1/categories/{id}`, `PUT /api/v1/categories/{id}`, `DELETE /api/v1/categories/{id}` | Bearer JWT |
| Transactions | `POST /api/v1/transactions`, `GET /api/v1/transactions?categoryId=&type=`, `GET /api/v1/transactions/{id}`, `PUT /api/v1/transactions/{id}`, `DELETE /api/v1/transactions/{id}` | Bearer JWT |
| Income & Balance | `GET /api/v1/income`, `PUT /api/v1/income`, `POST /api/v1/income/add`, `GET /api/v1/balance` | Bearer JWT |
| Swagger UI | `http://localhost:8080/swagger-ui.html` (and `/v3/api-docs`) | Public |

---

## Documentation Index

- [Manual Walkthrough](docs/walkthrough.md) — Step-by-step guide to run locally or via Compose, verify Flyway/Actuator, run `./mvnw clean verify`, and test all endpoints.
- [Architecture & Modules](docs/architecture.md) — System design, module breakdown, dependency management, and component overview.
- [gRPC Contracts](docs/grpc-contracts.md) — Complete reference for `profile.proto`, `expense.proto`, and `crud/*.proto`.
- [Database & Docker Setup](docs/database-and-docker.md) — PostgreSQL Compose configuration, `entrypoint.sh` multi-DB provisioning, and Postgres 18 volume layout.
- [Development History & Roadmap](docs/development-and-roadmap.md) — Git commit history walkthrough, build notes, and next implementation milestones.
- [DevOps Implementation Roadmap](docs/PLAN.md) — Current-state DevOps assessment, phased roadmap (Phases A–H), security/resilience gaps, and testing strategy.

---

## License

Licensed under the **Apache License, Version 2.0**. See [`LICENSE`](LICENSE) for full terms.
