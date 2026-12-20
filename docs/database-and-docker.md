# Database & Docker Setup

The repository uses Docker Compose ([`compose.yaml`](../compose.yaml)), `@sha256`-pinned multi-stage non-root `Dockerfile`s per deployable service, and [`entrypoint.sh`](../entrypoint.sh) to run the full 6-container microservices stack (plus an optional Prometheus + Grafana overlay).

---

## Environment Variables (`.env`)

Secrets and ports are injected from `.env` (gitignored; copy from [`.env.example`](../.env.example)):

```bash
cp .env.example .env
./scripts/generate-eddsa-keys.sh ed25519-v1   # EdDSA/Ed25519 JWT keypair under ./keys/
openssl rand -hex 24                          # POSTGRES_PASSWORD, PROFILE_DB_PASSWORD, EXPENSE_DB_PASSWORD
```

| Variable | Purpose |
| :--- | :--- |
| `SPRING_PROFILES_ACTIVE` | `prod` in Docker Compose (requires explicit JWT keys/secrets and DB passwords with no fallback defaults) |
| `POSTGRES_USER` / `POSTGRES_PASSWORD` / `POSTGRES_PORT` | Superuser credentials and host port (`5432`) for `postgres-db` |
| `PROFILE_DB_NAME` / `PROFILE_DB_USER` / `PROFILE_DB_PASSWORD` | Dedicated database and least-privilege owner role for `profile-service` |
| `EXPENSE_DB_NAME` / `EXPENSE_DB_USER` / `EXPENSE_DB_PASSWORD` | Dedicated database and least-privilege owner role for `expense-service` |
| `REDIS_PORT` | Host port (`6379`) for `redis-rate-limiter` |
| `JWT_ALGORITHM` / `JWT_ACTIVE_KEY_ID` | Signing algorithm (`EdDSA` recommended; `HS256` legacy fallback) and active `kid` header |
| `JWT_KEYS_HOST_DIR` / `JWT_EDDSA_*` | Mounted `./keys` directory (`/run/keys:ro`), active key files, and `previous/` public key dir for zero-downtime rotation |
| `JWT_JWKS_URI` / `JWT_JWKS_CACHE_TTL` / `JWT_JWKS_MIN_REFETCH_INTERVAL` / `JWT_JWKS_CACHE_MAX_AGE_SECONDS` | JWKS endpoint (`http://profile-service:8081/.well-known/jwks.json`) and verifier cache/refetch throttling |
| `JWT_SECRET` / `JWT_PREVIOUS_KEYS` | Optional legacy `HS256` signing secret and comma-separated previous verification keys (`kid:secret`) |
| `RATE_LIMIT_ENABLED` / `RATE_LIMIT_FAIL_OPEN` | Toggle and fail-open behavior for the 4-tier Redis Token Bucket rate limiter |
| `AUTH_RATE_*` / `READ_RATE_*` / `WRITE_RATE_*` / `REPORT_RATE_*` | Replenish rate and burst capacity per tier (`auth`, `read`, `write`, `report`) |

---

## Full-Stack Compose Topology (`compose.yaml`)

| Container | Image / Dockerfile | Ports | Healthcheck |
| :--- | :--- | :--- | :--- |
| `postgres-db` | `postgres:18-alpine` | `5432:5432` | `pg_isready -U ${POSTGRES_USER:-postgres}` |
| `redis-rate-limiter` | `redis:7-alpine` | `6379:6379` | `redis-cli ping` |
| `eureka-service` | [`eureka-service/Dockerfile`](../eureka-service/Dockerfile) | `8761:8761` | `GET /actuator/health/readiness` |
| `profile-service` | [`profile-service/Dockerfile`](../profile-service/Dockerfile) | `8081:8081`, `9091:9091` | `GET /actuator/health/readiness` |
| `expense-service` | [`expense-service/Dockerfile`](../expense-service/Dockerfile) | `8082:8082`, `9092:9092` | `GET /actuator/health/readiness` |
| `api-gateway` | [`api-gateway/Dockerfile`](../api-gateway/Dockerfile) | `8080:8080` | `GET /actuator/health/readiness` |

- **Non-root, pinned, graceful containers:** All 4 Java services build in `maven:3.9-eclipse-temurin-21@sha256:99e61abc...` and run in `eclipse-temurin:21-jre-alpine@sha256:5d7689f4...` (with `apk upgrade --no-cache`) as `appuser:appgroup`, using `exec java` (PID 1 for direct `SIGTERM`), `-XX:MaxRAMPercentage=75.0`, and `stop_grace_period: 45s` (`timeout-per-shutdown-phase: 30s`).
- **PostgreSQL 18+ volume mount:** `pg_data:/var/lib/postgresql` supports Postgres 18 `pg_cluster` layout.
- **Optional observability overlay:** [`observability/compose.observability.yml`](../observability/compose.observability.yml) adds `prom/prometheus:v3.2.1` (`:9090`) and `grafana/grafana:11.5.2` (`:3000`).

---

## Published Docker Hub Images (`e0f96fe`)

All 4 images were built, scanned with `aquasec/trivy:0.70.0` (0 OS / 0 JAR CVEs after patching `guava:33.7.2-jre` and applying [`.trivyignore`](../.trivyignore)), and pushed to Docker Hub:

| Image | Tags | Digest |
| :--- | :--- | :--- |
| `docker.io/krrishmahar/eureka-service` | `e0f96fe`, `latest` | `sha256:e0507017ada456719fffd63d925c66599ad0fe83225a27ae6bab98b6b79834e9` |
| `docker.io/krrishmahar/api-gateway` | `e0f96fe`, `latest` | `sha256:19b7bffc59c1164294630a48bba0f3a4817c5eab39dee9242f7fdb1aecbdf2dd` |
| `docker.io/krrishmahar/profile-service` | `e0f96fe`, `latest` | `sha256:50909db1db1fa6f1d9f09650e92789fd10eace070cd594befa2b3b4afb87e155` |
| `docker.io/krrishmahar/expense-service` | `e0f96fe`, `latest` | `sha256:2d25a86ee04593c6e350983c449d0c5d80d0488925f9d9e002d0098ba58cd5d0` |

### Local Trivy Scan & Push Workflow

```bash
# Build
for svc in eureka-service api-gateway profile-service expense-service; do
  docker build -f "${svc}/Dockerfile" -t "krrishmahar/${svc}:latest" .
done

# Scan with Trivy (matching CI security.yml)
for svc in eureka-service api-gateway profile-service expense-service; do
  docker run --rm \
    -v /var/run/docker.sock:/var/run/docker.sock \
    -v "$PWD/.trivyignore:/tmp/.trivyignore:ro" \
    aquasec/trivy:0.70.0 image \
    --ignorefile /tmp/.trivyignore \
    --pkg-types os,library \
    --severity CRITICAL,HIGH \
    --ignore-unfixed \
    --exit-code 1 \
    "krrishmahar/${svc}:latest"
done

# Tag & push
SHA=$(git rev-parse --short HEAD)
docker login -u krrishmahar
for svc in eureka-service api-gateway profile-service expense-service; do
  docker tag "krrishmahar/${svc}:latest" "krrishmahar/${svc}:${SHA}"
  docker push "krrishmahar/${svc}:${SHA}"
  docker push "krrishmahar/${svc}:latest"
done
```

> [!NOTE]
> `com.google.guava:guava` (`CVE-2026-102554`) is patched directly to `33.7.2-jre` in [`pom.xml`](../pom.xml). The 3 Spring Framework `6.2.19` CVEs (`CVE-2026-47884`, `CVE-2026-47890`, `CVE-2026-47892`) are temporarily suppressed in [`.trivyignore`](../.trivyignore) (`exp:2027-06-30`) because `6.2.20` is commercial-only and none of the affected features (`XsltView`, SSE view fragments, `RouterFunction`) are used.

---

## Multi-Database Initialization & Flyway Migrations

On first empty volume initialization, [`entrypoint.sh`](../entrypoint.sh) provisions dedicated password-bearing database owners and grants schema `public` ownership:

- `expense_tracker_profile_service` owned by `${PROFILE_DB_USER}`
- `expense_tracker_expense_service` owned by `${EXPENSE_DB_USER}`

Both domain services manage schemas with **Flyway** (`spring.jpa.hibernate.ddl-auto: validate`):
- `profile-service`: [`V1__init_profiles.sql`](../profile-service/src/main/resources/db/migration/V1__init_profiles.sql), [`V2__performance_indexes.sql`](../profile-service/src/main/resources/db/migration/V2__performance_indexes.sql)
- `expense-service`: [`V1__init_expense.sql`](../expense-service/src/main/resources/db/migration/V1__init_expense.sql), [`V2__performance_indexes.sql`](../expense-service/src/main/resources/db/migration/V2__performance_indexes.sql)

---

## Common Commands

Build and start the full stack (with optional Prometheus/Grafana):

```bash
docker compose up -d --build
docker compose -f compose.yaml -f observability/compose.observability.yml up -d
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
