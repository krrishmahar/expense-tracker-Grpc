# Database & Docker Setup

The repository uses Docker Compose ([`compose.yaml`](../compose.yaml)) and a custom initialization script ([`entrypoint.sh`](../entrypoint.sh)) to run a single PostgreSQL instance hosting isolated databases for each domain microservice.

---

## Compose Configuration (`compose.yaml`)

| Setting | Value | Notes |
| :--- | :--- | :--- |
| Service name | `postgres` | Single database service |
| Image | `postgres:alpine` | Alpine-based official PostgreSQL image |
| Container name | `postgres-db` | Fixed container name |
| Restart policy | `unless-stopped` | Restarts automatically across host reboots |
| Port mapping | `5432:5432` | Standard PostgreSQL port exposed on localhost |
| `POSTGRES_PASSWORD` | `${POSTGRES_PASSWORD:-postgres}` | Defaults to `postgres` when unset |
| `POSTGRES_MULTIPLE_DATABASES` | `expense_tracker_profile_service, expense_tracker_expense_service` | Comma-separated list consumed by `entrypoint.sh` |
| Healthcheck | `pg_isready -U postgres` | `interval: 5s`, `timeout: 5s`, `retries: 5` |
| Data volume | `pg_data:/var/lib/postgresql` | Named Docker volume (see Postgres 18 note below) |
| Init script mount | `./entrypoint.sh:/docker-entrypoint-initdb.d/init-multiple-dbs.sh:ro` | Executed automatically on first empty data initialization |

> [!NOTE]
> **PostgreSQL 18 Volume Mount (`pg_data:/var/lib/postgresql`):** Commit `6bc052f` intentionally changed the mount path from `/var/lib/postgresql/data` to `/var/lib/postgresql` to align with PostgreSQL 18+ image data directory / `pg_cluster` layout changes.

---

## Multi-Database Initialization (`entrypoint.sh`)

On first container startup (when the `pg_data` volume is uninitialized), PostgreSQL executes `/docker-entrypoint-initdb.d/init-multiple-dbs.sh` ([`entrypoint.sh`](../entrypoint.sh)):

1. Reads `POSTGRES_MULTIPLE_DATABASES`.
2. Splits on commas (`tr ',' ' ' | xargs`) and iterates over each database name.
3. For each entry `$database`, executes against `postgres` using `$POSTGRES_USER`:
   ```sql
   CREATE USER <database>;
   CREATE DATABASE <database>;
   GRANT ALL PRIVILEGES ON DATABASE <database> TO <database>;
   ```

### Provisioned Databases & Users

| Service | Database Name | Created User |
| :--- | :--- | :--- |
| `profile-service` | `expense_tracker_profile_service` | `expense_tracker_profile_service` |
| `expense-service` | `expense_tracker_expense_service` | `expense_tracker_expense_service` |

> [!TIP]
> Because `CREATE USER <database>;` creates users without a password and `GRANT ALL PRIVILEGES ON DATABASE` does not automatically grant schema privileges (`public` schema in PostgreSQL 15+), when wiring `spring.datasource.*` in `profile-service` and `expense-service` you will either connect as `postgres` (with `POSTGRES_PASSWORD`), set passwords / schema ownership for the per-service users, or update `entrypoint.sh` accordingly.

---

## Common Commands

Start PostgreSQL in the background:

```bash
docker compose up -d
```

Check container and healthcheck status:

```bash
docker compose ps
```

List databases inside the running container:

```bash
docker exec -it postgres-db psql -U postgres -c "\l"
```

Reset and re-run `entrypoint.sh` (destroys existing database data):

```bash
docker compose down -v
docker compose up -d
```
