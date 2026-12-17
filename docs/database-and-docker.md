# Database & Docker Setup

The repository uses Docker Compose ([`compose.yaml`](../compose.yaml)), multi-stage non-root `Dockerfile`s per deployable service, and [`entrypoint.sh`](../entrypoint.sh) to run the full 5-container microservices stack.

---

## Environment Variables (`.env`)

Secrets and ports are injected from `.env` (gitignored; copy from [`.env.example`](../.env.example)):

```bash
cp .env.example .env
openssl rand -hex 64   # JWT_SECRET
openssl rand -hex 24   # POSTGRES_PASSWORD, PROFILE_DB_PASSWORD, EXPENSE_DB_PASSWORD
```

| Variable | Purpose |
| :--- | :--- |
| `SPRING_PROFILES_ACTIVE` | `prod` in Docker Compose (requires explicit `JWT_SECRET` and `DB_PASSWORD` with no fallback defaults) |
| `POSTGRES_USER` / `POSTGRES_PASSWORD` / `POSTGRES_PORT` | Superuser credentials and host port (`5432`) for `postgres-db` |
| `PROFILE_DB_NAME` / `PROFILE_DB_USER` / `PROFILE_DB_PASSWORD` | Dedicated database and least-privilege owner role for `profile-service` |
| `EXPENSE_DB_NAME` / `EXPENSE_DB_USER` / `EXPENSE_DB_PASSWORD` | Dedicated database and least-privilege owner role for `expense-service` |
| `JWT_SECRET` / `JWT_EXPIRATION_MS` | Shared HMAC JWT signing secret (`>= 32` bytes; `openssl rand -hex 64`) and TTL |

---

## Full-Stack Compose Topology (`compose.yaml`)

| Container | Image / Dockerfile | Ports | Healthcheck |
| :--- | :--- | :--- | :--- |
| `postgres-db` | `postgres:18-alpine` | `5432:5432` | `pg_isready -U ${POSTGRES_USER:-postgres}` |
| `eureka-service` | [`eureka-service/Dockerfile`](../eureka-service/Dockerfile) | `8761:8761` | `GET /actuator/health/readiness` |
| `profile-service` | [`profile-service/Dockerfile`](../profile-service/Dockerfile) | `8081:8081`, `9091:9091` | `GET /actuator/health/readiness` |
| `expense-service` | [`expense-service/Dockerfile`](../expense-service/Dockerfile) | `8082:8082`, `9092:9092` | `GET /actuator/health/readiness` |
| `api-gateway` | [`api-gateway/Dockerfile`](../api-gateway/Dockerfile) | `8080:8080` | `GET /actuator/health/readiness` |

- **Non-root containers:** All 4 Java services build in `maven:3.9-eclipse-temurin-21` and run in `eclipse-temurin:21-jre-alpine` as `appuser:appgroup` with `-XX:MaxRAMPercentage=75.0`.
- **PostgreSQL 18+ volume mount:** `pg_data:/var/lib/postgresql` supports Postgres 18 `pg_cluster` layout.

---

## Multi-Database Initialization & Flyway Migrations

On first empty volume initialization, [`entrypoint.sh`](../entrypoint.sh) provisions dedicated password-bearing database owners and grants schema `public` ownership:

- `expense_tracker_profile_service` owned by `${PROFILE_DB_USER}`
- `expense_tracker_expense_service` owned by `${EXPENSE_DB_USER}`

Both domain services manage schemas with **Flyway** (`spring.jpa.hibernate.ddl-auto: validate`):
- [`V1__init_profiles.sql`](../profile-service/src/main/resources/db/migration/V1__init_profiles.sql)
- [`V1__init_expense.sql`](../expense-service/src/main/resources/db/migration/V1__init_expense.sql)

---

## Common Commands

Build and start the full stack:

```bash
docker compose up -d --build
docker compose ps
```

Check Flyway migration history:

```bash
docker exec postgres-db psql -U postgres -d expense_tracker_profile_service -c "SELECT version, description, success FROM flyway_schema_history;"
docker exec postgres-db psql -U postgres -d expense_tracker_expense_service -c "SELECT version, description, success FROM flyway_schema_history;"
```

Reset and re-initialize databases from scratch (destroys existing database data):

```bash
docker compose down -v
docker compose up -d --build
```
