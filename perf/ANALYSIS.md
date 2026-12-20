# Architecture & Performance Bottleneck Analysis

## 1. Request Flow & Where Limits Apply

```text
Client
  -> api-gateway (:8080, Spring Cloud Gateway WebFlux, Netty event loop)
     1. JwtAuthenticationWebFilter (EdDSA/Ed25519 via 5m cached JWKS + 30s unknown-kid cooldown)
     2. Authorization (Spring Security reactive chain)
     3. GatewayRateLimitWebFilter (atomic Redis Lua Token Bucket: auth | read | write | report)
     4. Controller -> GrpcResilienceExecutor (Bulkhead=25, TimeLimiter=5.5s, CircuitBreaker, Retry=reads)
     5. GrpcStubResolver (reuses ManagedChannel per target, 5s gRPC deadline, round-robin)
  -> HTTP/2 gRPC (NOT rate-limited by gateway public filter)
     - profile-service (:9091, GrpcServerMetricsInterceptor) -> HikariCP (max=20) -> PostgreSQL
     - expense-service (:9092, GrpcServerMetricsInterceptor) -> HikariCP (max=20) -> PostgreSQL
```

## 2. Why Earlier k6 Results Showed 51%–100% Failures

1. **Single shared user across all VUs:** Previously, `setup()` registered **one** user, so 10–150 VUs all collided on the exact same `user:<email>` Redis bucket (`20 RPS` cap).
2. **Coarse 2-bucket policy:** `GET` reads, `POST/PUT/DELETE` writes, and `/api/v1/balance` aggregations all shared one `20 RPS / 40 burst` bucket.
3. **k6 metric conflation:** `http_req_failed` counts every non-`2xx`/`3xx` status as a failure, even in rate-limit/stress/spike tests where `429` is an expected protection signal. Meanwhile, fast `429` rejections artificially dragged aggregate `http_req_duration` downward (`med=2.48ms` all vs `med=5.06ms` actual `200`s).

## 3. Code & Database Bottlenecks Identified

### Bottleneck 1 — Functional Index Bypass (`LOWER(owner_email)`) [FIXED]
- **Evidence:** `V1__init_expense.sql` and `V1__init_profiles.sql` created B-tree indexes/unique constraints on raw `email` / `owner_email`, while JPA queries used `LOWER(t.ownerEmail) = LOWER(:ownerEmail)` / `IgnoreCase`.
- **Impact:** PostgreSQL cannot satisfy `LOWER(col)` predicates with a raw B-tree index → sequential scans on login, registration, category checks, transaction lists, and balance aggregations as tables grow.
- **Fix:** Added `V2__performance_indexes.sql` in both services creating functional `LOWER(...)` indexes (`idx_profiles_email_lower`, `idx_categories_owner_lower`, `idx_income_owner_lower`, `idx_transactions_owner_lower_date`, `idx_transactions_owner_lower_type`).
- **Validation:** Both Flyway `V2` migrations applied cleanly on live PostgreSQL 18 (`success = t`).

### Bottleneck 2 — Missing Foreign Key Index on `transactions(category_id)` [FIXED]
- **Evidence:** PostgreSQL does not auto-index FK columns; `CategoryService.updateCategory/deleteCategory` call `transactionRepository.existsByCategory_Id(id)`.
- **Impact:** Full sequential scan of `transactions` on every category delete/type change.
- **Fix:** Added `idx_transactions_category_id` in `expense-service` `V2__performance_indexes.sql`.

### Bottleneck 3 — Double SQL Aggregation in `BalanceService.getBalance()` [FIXED]
- **Evidence:** `BalanceService` previously executed two separate `SUM(t.amount)` queries (one `INCOME`, one `EXPENSE`) plus one `income` query = 3 SQL round-trips per `/api/v1/balance`.
- **Impact:** 2x transaction index/table scans on the hottest reporting endpoint.
- **Fix:** Replaced with single-pass conditional `SUM(CASE WHEN ...)` (`TransactionRepository.sumIncomeAndExpenseByOwner`), preserving exact `BigDecimal` math.
- **Validation:** `BalanceServiceTest` updated & passing; live `e2e.js` verified exact `749.50` / `700.00` balances.

### Bottleneck 4 — `POST /api/v1/auth/login` Retried 3x on Timeout [FIXED]
- **Evidence:** `AuthController.login` passed `idempotent = true` to `callProfileGrpc(...)`, enabling Resilience4j `Retry` (`max-attempts: 3`) on BCrypt password verification.
- **Impact:** Under CPU saturation, retrying logins amplifies BCrypt CPU demand by up to **300%**.
- **Fix:** Changed `AuthController.login` to `idempotent = false`.

### Bottleneck 5 — Hardcoded `Retry-After: 1` & Missing Telemetry [FIXED]
- **Evidence:** `GatewayRateLimitWebFilter` used Spring Cloud Gateway's `RedisRateLimiter` (always returning `Retry-After: 1`) instead of the existing atomic `RedisTokenBucketRateLimiter` (`token_bucket.lua`), and emitted zero custom rate-limit / Redis / gRPC metrics.
- **Fix:** Wired `GatewayRateLimitWebFilter` to `RedisTokenBucketRateLimiter` with 4 endpoint-sensitivity policies, exact computed `Retry-After` (`ceil(retryAfterMs / 1000)`), `X-RateLimit-Policy`, and low-cardinality Micrometer metrics (`gateway.ratelimit.decisions`, `gateway.ratelimit.redis.latency`, `grpc.client.requests`, `grpc.server.requests`).

### Bottleneck 6 — Unbounded `listTransactions()` Query [DOCUMENTED — NOT BROKEN]
- **Evidence:** `TransactionRepository.findFiltered` returns `List<TransactionEntity>` with no `LIMIT` / pagination.
- **Impact:** Users with 10k+ transactions will cause high heap/GC pressure and oversized gRPC frames.
- **Recommended next step:** Add optional `pageSize` + `pageToken` (keyset pagination on `(occurred_at DESC, transaction_id DESC)`) to `ListTransactionsRequest` / `ListTransactionsResponse` in `crud/transaction.proto` in a backward-compatible proto expansion.

### Bottleneck 7 — `GrpcStubResolver.resolveTarget()` Discovery Lookup per Call [DOCUMENTED]
- **Evidence:** Calls `discoveryClient.getInstances(...)` on every RPC (reusing `ManagedChannel`s from `channelCache` correctly).
- **Impact:** Minimal locally; under very high RPS consider caching the instance list briefly (`1–5s`) or using gRPC client-side DNS/load balancing in Kubernetes.

## 4. Rate-Limit Policy Rationale (Small Production Deployment)

| Policy | Endpoints | Identity Key | Replenish | Burst | Reasoning |
|---|---|---|---:|---:|---|
| `auth` | `/api/v1/auth/**` | `rl:auth:ip:<ip>` | 10/s | 20 | Bounds BCrypt CPU & brute force per IP while tolerating NAT offices |
| `read` | `GET` profile/categories/tx/income | `rl:read:user:<principal>` | 60/s | 120 | Smooth dashboard/tab loads without false `429`s |
| `write` | `POST/PUT/DELETE` mutations | `rl:write:user:<principal>` | 25/s | 50 | Protects DB write pool while permitting batch entry bursts |
| `report` | `GET /api/v1/balance` | `rl:report:user:<principal>` | 15/s | 30 | Protects SQL aggregation queries from starving reads/writes |
| gRPC | `:9091`, `:9092` | Trusted internal network | Unlimited | Unlimited | Public HTTP limits never throttle internal service-to-service gRPC |
