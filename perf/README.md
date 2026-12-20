# Performance Testing Suite (REST, gRPC, Rate Limiting & Resilience)

This suite measures **realistic, trustworthy performance** across the full Expense Tracker stack:

```text
Client -> api-gateway (:8080, WebFlux + EdDSA/JWKS + Redis Token Bucket + Resilience4j)
       -> Eureka (:8761) / static HTTP/2 gRPC channel reuse
       -> profile-service (:9091 gRPC / :8081 REST) -> PostgreSQL (expense_tracker_profile_service)
       -> expense-service (:9092 gRPC / :8082 REST) -> PostgreSQL (expense_tracker_expense_service)
```

## Scripts (`perf/k6/`)

| Script | Target Environment | Purpose | Expected `429` Handling |
|---|---|---|---|
| `baseline.js` | Docker Compose / deployed | 1–5 VUs, healthy latency & throughput baseline | `429` is a failure (`rate==0`) |
| `load.js` | Docker Compose / deployed | Gradual ramp, multi-user read/write/report mix | `429` must stay `<2%` |
| `rate-limit.js` | Docker Compose / deployed | Below/at/above limits, `Retry-After`, recovery, user isolation | `429` expected (`expectedStatuses`) |
| `stress.js` | Docker Compose / deployed | Progressive ramp past capacity; observe plateau & graceful `429` | `429` expected; `5xx < 5%` |
| `spike.js` | Docker Compose / deployed | Sudden burst + return to baseline + recovery | `429` expected; `5xx < 2%` |
| `scalability.js` | 1 or multiple gateways (`GATEWAY_URLS`) | Compare 1 vs N instances with shared Redis limits | `429` counted separately |
| `grpc-load.js` | Direct gRPC (`:9091`, `:9092`) | Native `k6/net/grpc` unary RPC latency, throughput, channel reuse | N/A (gRPC status codes) |
| `e2e.js` | Docker Compose / deployed | Full lifecycle per isolated user (register → CRUD → balance → cleanup) | `429` is a failure (`rate==0`) |

## Running Tests

Copy sample env (no secrets): `cp perf/.env.perf.example perf/.env.perf`

```bash
# Quick runnable scripts (automatically compute p50/p90/p95/p99)
./perf/run-k6.sh baseline -e VUS=3 -e DURATION=30s
./perf/run-k6.sh load -e VUS=15 -e USER_POOL=20 -e DURATION=1m
./perf/run-k6.sh rate-limit
./perf/run-k6.sh stress -e MAX_VUS=60 -e USER_POOL=30
./perf/run-k6.sh spike -e SPIKE_VUS=50 -e USER_POOL=20
./perf/run-k6.sh endurance -e VUS=10 -e DURATION=10m
./perf/run-k6.sh grpc-load -e VUS=10 -e DURATION=30s
./perf/run-k6.sh e2e -e VUS=5 -e ITERATIONS=10

# Multi-instance scalability test (start a 2nd api-gateway on :18080 pointing to the same Redis)
./perf/run-k6.sh scalability -e GATEWAY_URLS=http://localhost:8080,http://localhost:18080 -e USER_POOL=40

# Optional JVM micro-suite (no Docker or k6 required)
./mvnw -B -pl api-gateway -Dtest=ResilienceAndRateLimitPerfTest test
```

## Interpreting Metrics Correctly

Every summary strictly separates:
- **Total HTTP throughput** (all responses including `429`)
- **Successful (`2xx`) throughput** (actual completed business requests)
- **Rate-limited (`429`) rate** (protection working — **never** counted as `2xx` success or `5xx` failure)
- **Client errors (`4xx != 429`)**, **Server errors (`5xx`)**, and **Unexpected responses**
- **Success (`2xx`) latency (`p50/p90/p95/p99`)** separately from all-HTTP latency (since fast `429` rejections artificially lower aggregate latency!)

## Optional Prometheus + Grafana Observability

```bash
docker compose -f compose.yaml -f observability/compose.observability.yml up -d
# Prometheus: http://localhost:9090
# Grafana:    http://localhost:3000  (admin / $GRAFANA_ADMIN_PASSWORD)
```

See [observability/promql-examples.md](../observability/promql-examples.md) and dashboard JSON at `observability/grafana/dashboards/expense-tracker.json`.

## Important Assumptions & Load-Generator Hygiene

- `setup()` provisions isolated users with distinct emails and synthetic `TEST-NET-3` `X-Forwarded-For` headers so single-user buckets do not distort concurrency tests. (In production, only trust `X-Forwarded-For` from your ingress/reverse proxy!)
- Do **not** run load tests against production without explicit authorization.
- Record host CPU, memory, and network (`docker stats --no-stream`) during high-RPS tests so you know whether the target or `k6` itself is saturated.
