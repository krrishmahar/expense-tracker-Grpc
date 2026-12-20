# Manual Walkthrough: Running, Migrating, Testing & Verifying

This guide walks through running the entire `expense-tracker-Grpc` platform manually—both locally with Maven + Java 21 and with the full Docker Compose stack—along with database migrations, automated tests, health checks, and end-to-end API testing.

---

## Prerequisites

1. **Java 21** (via SDKMAN or system JDK):
   ```bash
   source "$HOME/.sdkman/bin/sdkman-init.sh"
   java -version   # expect 21.x
   ```
   *(If using Fish shell, add `~/.sdkman/candidates/java/current/bin` via `fish_add_path ~/.sdkman/candidates/java/current/bin`.)*
2. **Docker & Docker Compose** (`docker compose version`).
3. **Environment file (`.env`) & EdDSA JWT keys:**
   ```bash
   cp .env.example .env
   ./scripts/generate-eddsa-keys.sh ed25519-v1
   ```
   Generate strong database passwords and put them in `.env`:
   ```bash
   openssl rand -hex 24   # POSTGRES_PASSWORD, PROFILE_DB_PASSWORD, EXPENSE_DB_PASSWORD
   ```
   *(Optionally install local Gitleaks pre-commit hooks with `./scripts/install-hooks.sh`.)*

---

## Option A: Run the Full Stack with Docker Compose

### 1. Start PostgreSQL, Redis & All 4 Services

```bash
docker compose up -d --build
```

Optional Prometheus + Grafana observability overlay:

```bash
docker compose -f compose.yaml -f observability/compose.observability.yml up -d
```

Startup order is enforced automatically by health checks in [`compose.yaml`](../compose.yaml):
1. `postgres-db` (`postgres:18-alpine`) runs [`entrypoint.sh`](../entrypoint.sh) on first volume initialization to create `expense_tracker_profile_service` (owned by `profile_svc_user`) and `expense_tracker_expense_service` (owned by `expense_svc_user`).
2. `redis-rate-limiter` (`redis:7-alpine`) serves atomic 4-tier Token Bucket rate limiting state.
3. `eureka-service` starts on `:8761` and becomes ready.
4. `profile-service` (`:8081` HTTP, `:9091` gRPC) and `expense-service` (`:8082` HTTP, `:9092` gRPC) run **Flyway** migrations (`V1` + `V2__performance_indexes.sql`), validate schemas (`hibernate.ddl-auto: validate`), and register with Eureka.
5. `api-gateway` (`:8080`) starts once Redis, Eureka, `profile-service`, and `expense-service` are healthy.

### 2. Verify Containers, Health Probes & Smoke Test

```bash
docker compose ps
curl -s http://localhost:8761/actuator/health/readiness
curl -s http://localhost:8081/actuator/health/readiness
curl -s http://localhost:8082/actuator/health/readiness
curl -s http://localhost:8080/actuator/health/readiness
./scripts/compose-smoke-test.sh
```

All readiness endpoints return `{"status":"UP"}` and `/actuator/prometheus` exposes scrape metrics on each service. You can view registered instances at `http://localhost:8761`, Prometheus at `http://localhost:9090`, and Grafana at `http://localhost:3000` (when the overlay is running).

---

## Option B: Run Services Manually on Your Host (Local Dev)

Use this mode when iterating on Java code directly from your terminal or IDE.

### 1. Start Only PostgreSQL in Docker

If the full Compose stack is running, stop the Java containers first (or run only `postgres`):

```bash
docker compose up -d postgres
```

Wait until `postgres-db` is `(healthy)`:

```bash
docker compose ps postgres
```

> [!NOTE]
> If `postgres-db` was previously initialized with different passwords in `pg_data`, reset the volume once so `entrypoint.sh` re-runs with your `.env` values:
> ```bash
> docker compose down -v
> docker compose up -d postgres
> ```

### 2. Build & Run All Tests with Maven Wrapper

```bash
./mvnw clean verify
```

What this executes:
1. Compiles all 6 `.proto` files in [`grpc-contracts`](../grpc-contracts) into Java messages & gRPC stubs (`ProfileServiceGrpc`, `ExpenseServiceGrpc`).
2. Compiles `eureka-service`, `api-gateway`, `profile-service`, and `expense-service`.
3. Runs all **68 Surefire tests** (`api-gateway`: 36, `profile-service`: 15, `expense-service`: 12, `grpc-contracts`: 5) and **5 Failsafe Testcontainers ITs** (`Postgres 18` + `Redis 7`).
4. Packages executable Spring Boot JARs in each module's `target/`.

To run tests for a single module:

```bash
./mvnw -pl expense-service test
./mvnw -pl profile-service test
./mvnw -pl api-gateway test
```

### 3. Start Each Service in Separate Terminals

Load `.env` into your shell (or pass dev defaults—`application.yml` provides local dev defaults when `SPRING_PROFILES_ACTIVE` is not `prod`):

**Terminal 1 — Eureka Server (`:8761`):**
```bash
java -jar eureka-service/target/eureka-service-1.0.0-SNAPSHOT.jar
```

**Terminal 2 — Profile Service (`:8081` HTTP / `:9091` gRPC):**
```bash
set -a && source .env && set +a
DB_HOST=localhost DB_USERNAME="$PROFILE_DB_USER" DB_PASSWORD="$PROFILE_DB_PASSWORD" \
  java -jar profile-service/target/profile-service-1.0.0-SNAPSHOT.jar
```

**Terminal 3 — Expense Service (`:8082` HTTP / `:9092` gRPC):**
```bash
set -a && source .env && set +a
DB_HOST=localhost DB_USERNAME="$EXPENSE_DB_USER" DB_PASSWORD="$EXPENSE_DB_PASSWORD" \
  java -jar expense-service/target/expense-service-1.0.0-SNAPSHOT.jar
```

**Terminal 4 — API Gateway (`:8080`):**
```bash
set -a && source .env && set +a
java -jar api-gateway/target/api-gateway-1.0.0-SNAPSHOT.jar
```

---

## Inspecting Flyway Migrations & PostgreSQL Tables

Check applied migrations in both databases:

```bash
docker exec postgres-db psql -U postgres -d expense_tracker_profile_service \
  -c "SELECT installed_rank, version, description, success FROM flyway_schema_history;"

docker exec postgres-db psql -U postgres -d expense_tracker_expense_service \
  -c "SELECT installed_rank, version, description, success FROM flyway_schema_history;"
```

List tables:

```bash
docker exec postgres-db psql -U postgres -d expense_tracker_profile_service -c "\dt"
docker exec postgres-db psql -U postgres -d expense_tracker_expense_service -c "\dt"
```

---

## End-to-End API Walkthrough via API Gateway (`:8080`)

Interactive Swagger UI is available **outside the `prod` profile** (`SPRING_PROFILES_ACTIVE` unset or `dev`; disabled and non-public in `prod`):
- Gateway: `http://localhost:8080/swagger-ui.html`
- Profile Service: `http://localhost:8081/swagger-ui.html`
- Expense Service: `http://localhost:8082/swagger-ui.html`

### 1. Register & Capture JWT

```bash
curl -s -X POST http://localhost:8080/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{"fullName":"Alice Dev","email":"alice@example.com","password":"secret123"}'
```

Or log in and store the token in `$TOKEN`:

```bash
TOKEN=$(curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"alice@example.com","password":"secret123"}' | python3 -c 'import sys,json; print(json.load(sys.stdin)["token"])')
```

### 2. Fetch Current Profile

```bash
curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/v1/profiles/me
```

### 3. Create Categories

```bash
CAT_ID=$(curl -s -X POST http://localhost:8080/api/v1/categories \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"name":"Cloud","type":"EXPENSE"}' | python3 -c 'import sys,json; print(json.load(sys.stdin)["id"])')
```

### 4. Set & Add Base Income

```bash
curl -s -X PUT http://localhost:8080/api/v1/income \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"amount":5000.00}'

curl -s -X POST http://localhost:8080/api/v1/income/add \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"amount":500.25}'
```

### 5. Create & Filter Transactions

```bash
TX_ID=$(curl -s -X POST http://localhost:8080/api/v1/transactions \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d "{\"amount\":1250.75,\"categoryId\":\"$CAT_ID\",\"type\":\"EXPENSE\",\"description\":\"VPS hosting\"}" \
  | python3 -c 'import sys,json; print(json.load(sys.stdin)["id"])')

curl -s -H "Authorization: Bearer $TOKEN" \
  "http://localhost:8080/api/v1/transactions?categoryId=$CAT_ID&type=EXPENSE"
```

### 6. Check Computed Balance

```bash
curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/v1/balance
# {"totalIncome":5500.25,"totalExpense":1250.75,"netBalance":4249.5}
```

### 7. Clean Up Resources

```bash
curl -i -X DELETE -H "Authorization: Bearer $TOKEN" "http://localhost:8080/api/v1/transactions/$TX_ID"
curl -i -X DELETE -H "Authorization: Bearer $TOKEN" "http://localhost:8080/api/v1/categories/$CAT_ID"
```

---

## Stopping & Resetting

```bash
docker compose down      # stop containers, keep PostgreSQL volume
docker compose down -v   # stop containers and wipe pg_data volume
```
