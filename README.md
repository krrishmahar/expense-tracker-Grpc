# Expense Tracker (gRPC Microservices)

A multi-module Spring Boot and Spring Cloud microservices backend for tracking personal income, expenses, categories, and net balances, built around shared **gRPC / Protocol Buffers** contracts (`grpc-contracts`), **Netflix Eureka** service discovery, **Spring Cloud Gateway (WebFlux)**, and **PostgreSQL**.

> [!NOTE]
> **Project Status:** All core services (`eureka-service`, `profile-service`, `expense-service`, `api-gateway`), `grpc-contracts`, `68` Surefire tests + `5` Testcontainers Failsafe ITs, EdDSA JWKS key rotation, 4-tier Redis rate limiting, Resilience4j, Flyway `V1`/`V2` migrations, Prometheus/Grafana overlay + k6 suite, `@sha256`-pinned non-root Dockerfiles (published to `docker.io/krrishmahar/<service>:{e0f96fe,latest}`), `buf.yaml`, Compose smoke test, and GitHub Actions CI + CodeQL + Gitleaks + Trivy (`.trivyignore`) + Dependabot are implemented and passing on `e0f96fe`. *(SonarQube CI awaits disabling Automatic Analysis in SonarCloud UI.)*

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
    Gateway --> Redis[("Redis 7\n4-tier rate limiter")]
```

---

## Repository Modules

| Module | Artifact ID | Role | Key Dependencies Configured | Current State |
| :--- | :--- | :--- | :--- | :--- |
| Root | `expense-tracker-parent` | Parent POM, BOMs (`spring-cloud-dependencies`, `spring-grpc-dependencies`), security overrides | Spring Boot `3.5.16`, Spring Cloud `2025.0.3`, Spring gRPC `0.11.0` (`grpc 1.74.0`, `protobuf 4.31.1`), `jjwt 0.13.0`, `guava 33.7.2-jre` | Configured |
| [`eureka-service`](eureka-service/pom.xml) | `eureka-service` | Service registry (`eureka-server` on port `8761`) | `spring-cloud-starter-netflix-eureka-server`, Actuator, `micrometer-registry-prometheus` | Runnable (`@EnableEurekaServer` verified on `:8761`) |
| [`api-gateway`](api-gateway/pom.xml) | `api-gateway` | Reactive REST-to-gRPC gateway facade, EdDSA JWKS cache, 4-tier Redis rate limiter, Resilience4j | WebFlux Gateway, Security, Redis Reactive, Resilience4j, Validation, Eureka client, `spring-grpc-client-spring-boot-starter`, `grpc-contracts`, `jjwt`, Prometheus, Springdoc OpenAPI, Lombok | Implemented (HTTP `:8080` -> gRPC via Eureka `grpc-port`, E2E verified) |
| [`profile-service`](profile-service/pom.xml) | `profile-service` | User registration, login, EdDSA/HS256 JWT issuance, JWKS endpoint, profile lookup | Web, Data JPA, Flyway, Security, Validation, Eureka client, `spring-grpc-spring-boot-starter`, `grpc-contracts`, PostgreSQL, `jjwt`, Prometheus, Springdoc OpenAPI, Lombok | Implemented (`ProfileService` gRPC `:9091` + REST `:8081`, `/.well-known/jwks.json`) |
| [`expense-service`](expense-service/pom.xml) | `expense-service` | Categories, transactions, income tracking, balance calculation | Web, Data JPA, Flyway, Security, Validation, Eureka client, `spring-grpc-spring-boot-starter`, `grpc-contracts`, PostgreSQL, `jjwt`, Prometheus, Springdoc OpenAPI, Lombok | Implemented (`ExpenseService` gRPC `:9092` + REST `:8082`, Flyway `V1`/`V2`) |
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

### 1. Create `.env` Secrets & EdDSA Keys

Copy [`.env.example`](.env.example) to `.env`, generate strong database passwords, and generate an Ed25519 JWT signing keypair (never commit `.env` or private keys):

```bash
cp .env.example .env
./scripts/generate-eddsa-keys.sh ed25519-v1
openssl rand -hex 24   # generate POSTGRES_PASSWORD, PROFILE_DB_PASSWORD, EXPENSE_DB_PASSWORD
```

### 2. Start the Full Stack with Docker Compose

[`compose.yaml`](compose.yaml) builds all 4 Spring Boot services (`@sha256`-pinned `eclipse-temurin:21-jre-alpine`, non-root `appuser`) and starts `postgres:18-alpine` (`postgres-db`), `redis:7-alpine` (`redis-rate-limiter`), `eureka-service`, `profile-service`, `expense-service`, and `api-gateway` with health checks and Flyway `V1`/`V2` migrations:

```bash
docker compose up -d --build
docker compose ps
```

Optional Prometheus + Grafana observability overlay:

```bash
docker compose -f compose.yaml -f observability/compose.observability.yml up -d
```

See [Database & Docker Documentation](docs/database-and-docker.md) for least-privilege DB provisioning, published Docker Hub images (`krrishmahar/<service>:{e0f96fe,latest}`), Trivy scanning, and reset commands.

### 3. Build, Test & Smoke Check

```bash
./mvnw -B verify
./scripts/compose-smoke-test.sh
```

### 4. API Gateway Endpoints (`http://localhost:8080`)

| Area | Endpoints | Auth |
| :--- | :--- | :--- |
| Auth & Profile | `POST /api/v1/auth/register`, `POST /api/v1/auth/login`, `GET /api/v1/profiles/me` | Public (`register`/`login`), Bearer JWT (`/me`) |
| Categories | `POST /api/v1/categories`, `GET /api/v1/categories`, `GET /api/v1/categories/{id}`, `PUT /api/v1/categories/{id}`, `DELETE /api/v1/categories/{id}` | Bearer JWT |
| Transactions | `POST /api/v1/transactions`, `GET /api/v1/transactions?categoryId=&type=`, `GET /api/v1/transactions/{id}`, `PUT /api/v1/transactions/{id}`, `DELETE /api/v1/transactions/{id}` | Bearer JWT |
| Income & Balance | `GET /api/v1/income`, `PUT /api/v1/income`, `POST /api/v1/income/add`, `GET /api/v1/balance` | Bearer JWT |
| JWKS (`profile-service`) | `GET http://localhost:8081/.well-known/jwks.json` | Public |
| Swagger UI (non-prod only) | `http://localhost:8080/swagger-ui.html` (and `/v3/api-docs`) | Disabled in `prod` |

---

## Documentation Index

- [Manual Walkthrough](docs/walkthrough.md) — Step-by-step guide to run locally or via Compose, verify Flyway/Actuator, run `./mvnw clean verify`, and test all endpoints.
- [Architecture & Modules](docs/architecture.md) — System design, module breakdown, dependency management, and component overview.
- [gRPC Contracts](docs/grpc-contracts.md) — Complete reference for `profile.proto`, `expense.proto`, and `crud/*.proto`.
- [Database & Docker Setup](docs/database-and-docker.md) — PostgreSQL Compose configuration, `entrypoint.sh` multi-DB provisioning, and Postgres 18 volume layout.
- [Development History & Roadmap](docs/development-and-roadmap.md) — Git commit history walkthrough, build notes, and next implementation milestones.
- [DevOps Implementation Roadmap](docs/PLAN.md) — Current-state DevOps assessment, completed phases (A–C, Step 3, core Phase G), security/Trivy status, and remaining hardening items.
- [Future Roadmap](docs/FUTURE_PLAN.md) — Spring Boot 4.x upgrade prerequisite, remaining observability (OTel/Loki/Alertmanager), Terraform IaC, CD/rollback, Kubernetes networking, and Envoy/Istio.
- [Performance Suite (`perf/`)](perf/README.md) — k6 load/stress/spike/endurance/rate-limit tests and analysis.

---

## License

Licensed under the **Apache License, Version 2.0**. See [`LICENSE`](LICENSE) for full terms.
