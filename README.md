# Expense Tracker (gRPC Microservices)

A multi-module Spring Boot and Spring Cloud microservices backend for tracking personal income, expenses, categories, and net balances, built around shared **gRPC / Protocol Buffers** contracts (`grpc-contracts`), **Netflix Eureka** service discovery, **Spring Cloud Gateway (WebFlux)**, and **PostgreSQL**.

> [!NOTE]
> **Project Status:** This repository is currently in the **scaffolding and contract-definition phase**. The Maven multi-module structure, Docker Compose PostgreSQL multi-database setup, and complete `.proto` gRPC service/message definitions are in place, while service implementations (gRPC servers/clients, REST controllers, JPA entities, security/JWT filters, and gateway routes) have not yet been written.

---

## Architecture Overview

```mermaid
flowchart LR
    Client["Client (HTTP / REST)"] --> Gateway["api-gateway\n(Spring Cloud Gateway WebFlux)"]
    Gateway -. "Service Discovery" .-> Eureka["eureka-service\n(Netflix Eureka Server :8761)"]
    Profile["profile-service\n(Auth & User Profiles)"] -. "Registers" .-> Eureka
    Expense["expense-service\n(Categories, Transactions, Income, Balance)"] -. "Registers" .-> Eureka
    Gateway -- "gRPC / HTTP (planned)" --> Profile
    Gateway -- "gRPC / HTTP (planned)" --> Expense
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
| Root | `expense-tracker-parent` | Parent POM, BOMs (`spring-cloud-dependencies`, `grpc-bom`), shared properties | Spring Boot `3.5.16`, Spring Cloud `2025.0.3`, gRPC `1.81.0` | Configured |
| [`eureka-service`](eureka-service/pom.xml) | `eureka-service` | Service registry (`eureka-server` on port `8761`) | `spring-cloud-starter-netflix-eureka-server` | Skeleton (`application.yml` configured; see [Architecture Notes](docs/architecture.md#observed-configuration-notes)) |
| [`api-gateway`](api-gateway/pom.xml) | `api-gateway` | Reactive API Gateway & JWT edge verification | `spring-cloud-starter-gateway-server-webflux`, Eureka client, `jjwt`, Lombok | Skeleton (`ApiGatewayApplication`) |
| [`profile-service`](profile-service/pom.xml) | `profile-service` | User registration, login, JWT issuance, profile lookup | Web, Data JPA, Security, Validation, Eureka client, PostgreSQL, `jjwt`, Springdoc OpenAPI, Lombok | Skeleton (`ProfileServiceApplication`) |
| [`expense-service`](expense-service/pom.xml) | `expense-service` | Categories, transactions, income tracking, balance calculation | Web, Data JPA, Security, Validation, Eureka client, PostgreSQL, `jjwt`, Springdoc OpenAPI, Lombok | Skeleton (`ExpenseServiceApplication`) |
| [`grpc-contracts`](grpc-contracts/pom.xml) | `grpc-contracts` | Shared `.proto` contracts and generated gRPC/Protobuf Java stubs | `grpc-protobuf`, `grpc-stub`, `protobuf-java-util`, `protobuf-maven-plugin` | `.proto` contracts complete (`ProfileService` & `ExpenseService`) |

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

- **Java:**
  - Root `pom.xml`, `api-gateway`, and `expense-service` target **Java 21** (`<java.version>21</java.version>`).
  - `grpc-contracts/pom.xml` currently configures **Java 25** (`maven.compiler.source`/`target` = `25`). Ensure an appropriate JDK is installed (or align the compiler target version) before compiling all modules together.
- **Maven:** Included via the Maven Wrapper (`./mvnw` / `mvnw.cmd`, configured for Maven `3.9.16`).
- **Docker & Docker Compose:** Required to run the PostgreSQL container defined in [`compose.yaml`](compose.yaml).

---

## Quick Start

### 1. Start PostgreSQL (Multi-Database Container)

[`compose.yaml`](compose.yaml) launches a `postgres:alpine` container (`postgres-db` on port `5432`) and uses [`entrypoint.sh`](entrypoint.sh) to initialize two dedicated databases and matching database users:

- `expense_tracker_profile_service`
- `expense_tracker_expense_service`

```bash
docker compose up -d
```

Optional environment variable:
- `POSTGRES_PASSWORD` (defaults to `postgres`)

See [Database & Docker Documentation](docs/database-and-docker.md) for volume details and inspection commands.

### 2. Build with Maven Wrapper

```bash
./mvnw clean install
```

> [!IMPORTANT]
> Check the JDK and POM notes in [Development & Roadmap](docs/development-and-roadmap.md) before running a full reactor build, especially regarding `grpc-contracts` targeting Java 25, `EurekaServiceApplication`'s package declaration, and aligned dependency versions.

---

## Documentation Index

- [Architecture & Modules](docs/architecture.md) — System design, module breakdown, dependency management, and current configuration gaps.
- [gRPC Contracts](docs/grpc-contracts.md) — Complete reference for `profile.proto`, `expense.proto`, and `crud/*.proto`.
- [Database & Docker Setup](docs/database-and-docker.md) — PostgreSQL Compose configuration, `entrypoint.sh` multi-DB provisioning, and Postgres 18 volume layout.
- [Development History & Roadmap](docs/development-and-roadmap.md) — Git commit history walkthrough, build notes, and next implementation milestones.

---

## License

Licensed under the **Apache License, Version 2.0**. See [`LICENSE`](LICENSE) for full terms.
