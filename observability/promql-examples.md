# Example PromQL Queries

All metrics use low-cardinality labels (`application`, `policy`, `outcome`, `service`, `method`, `code`, `status`) — never user IDs, emails, transaction IDs, or raw URLs.

- **Total Gateway Request Rate:**
  `sum(rate(http_server_requests_seconds_count{application="api-gateway"}[1m]))`
- **Successful (2xx) Request Rate:**
  `sum(rate(http_server_requests_seconds_count{application="api-gateway",status=~"2.."}[1m]))`
- **HTTP 429 Rate-Limit Rate:**
  `sum(rate(gateway_ratelimit_decisions_total{outcome="rejected"}[1m])) by (policy)`
- **HTTP 5xx Error Rate:**
  `sum(rate(http_server_requests_seconds_count{application="api-gateway",status=~"5.."}[1m]))`
- **Gateway p95 / p99 Latency (2xx only):**
  `histogram_quantile(0.95, sum(rate(http_server_requests_seconds_bucket{application="api-gateway",status=~"2.."}[1m])) by (le))`
  `histogram_quantile(0.99, sum(rate(http_server_requests_seconds_bucket{application="api-gateway",status=~"2.."}[1m])) by (le))`
- **gRPC Server Request Rate & p95 Latency:**
  `sum(rate(grpc_server_requests_seconds_count[1m])) by (service, method, code)`
  `histogram_quantile(0.95, sum(rate(grpc_server_requests_seconds_bucket[1m])) by (le, service))`
- **Redis Rate-Limiter Latency p95:**
  `histogram_quantile(0.95, sum(rate(gateway_ratelimit_redis_latency_seconds_bucket[1m])) by (le, policy))`
- **JVM Heap & Process CPU:**
  `sum(jvm_memory_used_bytes{area="heap"}) by (application)`
  `process_cpu_usage`
- **HikariCP Pool Saturation:**
  `hikaricp_connections_active / hikaricp_connections_max`
  `hikaricp_connections_pending`
