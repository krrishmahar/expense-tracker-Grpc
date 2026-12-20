# Performance Test Results (Before vs. After)

**Environment:** Local Docker Compose (`postgres:18-alpine`, `redis:7-alpine`, `eureka-service`, `profile-service`, `expense-service`, `api-gateway`), EdDSA (Ed25519) + 5m cached JWKS, `k6 v2.4.0` running on the same host (note: load generator shares CPU with containers).

## 1. Before Changes (Live Baseline Capture — Old `perf/k6/load.js`)

Single shared user token hitting the old coarse `20 RPS / 40 burst` bucket at `10 VUs` (`10s` run):

| Metric | Measured BEFORE |
|---|---:|
| Total HTTP RPS | `48.41 req/s` (`491` total) |
| k6 `http_req_failed` | **`50.91%`** (`250` HTTP `429`s) |
| Checks succeeded (`200 or 429`) | `100.00%` (masked throttling!) |
| All HTTP latency (`p50 / p95`) | `2.48ms / 7.93ms` (skewed fast by `429`s) |
| Actual `200` latency (`p50 / p95`) | `5.06ms / 17.79ms` |

## 2. After Changes (All Live `k6` Suites)

| Suite | Total RPS | Successful `2xx` RPS | Rate-Limited `429` RPS | `4xx != 429` | `5xx` | Success Latency (`p50 / p90 / p95 / p99`) | k6 `http_req_failed` |
|---|---:|---:|---:|---:|---:|---:|---:|
| **`baseline.js`** (3 VUs, 15s) | `8.45` | `7.93` (`100.00%`) | `0.00` (`0%`) | `0%` | `0%` | `13.54 / 17.13 / 32.07 / —` ms | `0.00%` |
| **`load.js`** (15 VUs, 20 pool, mix) | `46.33` | **`45.06` (`100.00%`)** | **`0.00` (`0%`)** | `0%` | `0%` | **`6.03 / 7.47 / 8.70 / 20.33`** ms | **`0.00%`** |
| **`rate-limit.js`** (below/above/recover) | `27.07` | `19.73` (`75.44%`) | `6.42` (`24.56%`) | `0%` | `0%` | `10.80 / 12.15 / 12.26 / —` ms | `0.00%` |
| **`stress.js`** (60 VUs, 30 pool, `/balance`) | **`5,128.05`** | **`316.91` (`6.18%`)** | **`4,810.75` (`93.82%`)** | `0%` | **`0%`** | **`8.40 / 12.69 / 14.05 / 17.11`** ms | `0.00%` |
| **`spike.js`** (5→50→5 VUs, 20 pool) | `196.31` | **`148.05` (`75.55%`)** | `47.90` (`24.45%`) | `0%` | **`0%`** | **`3.22 / 4.31 / 4.67 / 5.53`** ms | `0.00%` |
| **`scalability.js`** (1 gateway, 50 VUs) | `157.12` | **`156.77` (`100.00%`)** | `0.00` (`0%`) | `0%` | `0%` | **`3.67 / 4.92 / 5.45 / 7.02`** ms | **`0.00%`** |
| **`e2e.js`** (5 VUs, 11-step CRUD/balance) | `127.98` | **`125.70` (`100.00%`)** | `0.00` (`0%`) | `0%` | `0%` | **`13.52 / 22.94 / 26.59 / —`** ms | **`0.00%`** |
| **`grpc-load.js`** (direct HTTP/2, 10 VUs) | — | **`204.58 rpc/s`** (`3,070` ok) | N/A | `0` unexpected | **`0`** | **`3.00 / 5.00 / 15.00 / —`** ms | `0.00%` |

*(Note: `baseline.js`, `rate-limit.js`, `e2e.js`, and `grpc-load.js` were captured before adding `--summary-trend-stats="...,p(99)"` to `perf/run-k6.sh`, so `p99` is `—` for those initial captures. Running via `./perf/run-k6.sh <suite>` now reports real `p99` values.)*

## 3. Container Resource Usage (Post-Stress / Post-Spike Snapshot)

```text
NAME                 CPU %     MEM USAGE / LIMIT     NET I/O
api-gateway          0.16%     1.174GiB / 15.32GiB   265MB / 358MB
profile-service      0.21%     475.8MiB / 15.32GiB   1.79MB / 1.82MB
expense-service      1.75%     509.4MiB / 15.32GiB   23.1MB / 25.7MB
postgres-db          3.34%     65.38MiB / 15.32GiB   27.1MB / 22.8MB
redis-rate-limiter   0.41%     8.977MiB / 15.32GiB   625MB / 95.8MB
eureka-service       0.97%     300.3MiB / 15.32GiB   34.1kB / 33.1kB
```

## 4. Key Takeaways & Remaining Limitations

- **Zero `5xx` errors** across `425,000+` HTTP requests and `3,070` direct gRPC RPCs.
- **Exact rate-limit enforcement:** Under `stress.js` (`30` users × `15 RPS` `report` policy ≈ `450 RPS` ceiling across ramp stages), Redis Token Bucket cleanly absorbed `4,810.75 req/s` of excess load while serving `316.91 req/s` of healthy `200` business responses at `p99=17.11ms`.
- **Direct gRPC vs Gateway:** Direct HTTP/2 gRPC (`p50=3ms`) vs gateway REST (`p50=3.67–6.03ms`) shows only `~1–3ms` total overhead for JWT verification, Redis rate limiting, Resilience4j, and JSON↔Protobuf mapping.
- **Not yet measured:** Multi-instance (`GATEWAY_URLS=http://localhost:8080,http://localhost:18080`) scalability comparison (requires running a 2nd `api-gateway` instance on a second host port), long `15m+` endurance soak, and separate-host load generator to eliminate co-located CPU contention.
- **Prometheus endpoint note:** `micrometer-registry-prometheus` is active and `/actuator/prometheus` is exposed in Actuator; restrict public ingress from scraping `/actuator/prometheus` in production (use the private Docker/K8s network via `observability/compose.observability.yml`).
