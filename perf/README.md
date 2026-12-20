# Performance Testing Suite (Circuit Breakers & Rate Limiting)

This directory contains **5 performance test profiles** targeting `api-gateway` rate limiting (Redis Token Bucket) and resilience (Resilience4j `CircuitBreaker`, `Bulkhead`, `TimeLimiter`, `Retry`):

| Profile | Script | Goal |
|---|---|---|
| **Load** | `perf/k6/load.js` | Steady expected traffic; verify P95/P99 latency & error rate |
| **Stress** | `perf/k6/stress.js` | Ramp well past capacity; verify graceful `429`/`503`/`504` |
| **Spike** | `perf/k6/spike.js` | Sudden burst on `/api/v1/auth/login`; verify `429` + `Retry-After` |
| **Endurance** | `perf/k6/endurance.js` | Sustained soak (default `15m`); verify JWKS TTL refreshes & stability |
| **Scalability** | `perf/k6/scalability.js` | Stepped concurrency plateaus (`5 -> 20 -> 50 -> 100` VUs) |

## Running with k6 (against running Docker Compose stack)

```bash
./perf/run-k6.sh load
./perf/run-k6.sh stress
./perf/run-k6.sh spike
DURATION=15m ./perf/run-k6.sh endurance
./perf/run-k6.sh scalability
```

## Running the deterministic JVM suite (no Docker or k6 required)

```bash
./mvnw -B -pl api-gateway -Dtest=ResilienceAndRateLimitPerfTest test
```
