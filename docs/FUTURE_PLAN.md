# Expense Tracker Future Plan (Observability, Cloud IaC, CD, Kubernetes & Service Mesh)

This document holds the **deferred / future phases** moved out of [PLAN.md](PLAN.md) so the active roadmap stays focused on completing **Phase A/B polish**, **Rate Limiting & Resilience4j** in `api-gateway`, **Phase C (CI & standardized testing)**, and **Phase G (DevSecOps & edge security)**.

Each future track follows the 3-step learning-and-application loop:
1. **Learn the concept**
2. **Learn the toolset and alternatives**
3. **Apply it in this project**

---

## Sequenced Future Tracks

```mermaid
flowchart LR
    Active[PLAN.md Complete:<br/>Rate Limiting, Resilience4j,<br/>JWT Rotation, CI & Security Gates] --> Obs[Track 1 / Phase F:<br/>Observability<br/>Prometheus, Grafana, OTel, Loki]
    Obs --> IaC[Track 2 / Phase D:<br/>Terraform IaC & Secrets]
    IaC --> CD[Track 3 / Phase E:<br/>Continuous Delivery & Rollback]
    CD --> K8s[Track 4 / Phase H:<br/>Kubernetes Networking]
    K8s --> Mesh[Track 5 / Phase H+:<br/>Envoy & Istio Service Mesh]
```

> **Prerequisite gate:** Do not jump into Kubernetes or Istio before `api-gateway` rate limiting, Resilience4j, Testcontainers/smoke CI tests, security scans (Trivy, SAST, Gitleaks), and basic Prometheus metrics are working cleanly in Docker Compose.

---

## Track 1 (Phase F) — Learn & Apply Observability (`Started — ~20%`)

**Priority:** P1 (core metrics P0 before production). **Estimated effort:** 14–20 engineering hours.

### Already in place (from active baseline)
- Spring Boot Actuator `health` (`livenessstate`, `readinessstate`), `info`, and `metrics` endpoints exposed across all 4 deployables (`eureka-service`, `api-gateway`, `profile-service`, `expense-service`).
- Spring gRPC health service enabled on `profile-service` and `expense-service`.

### Step 1 & 2 — Concepts & Toolset
- **Metrics (RED / USE):** Rate, Errors, Duration for HTTP/gRPC endpoints; Utilization, Saturation, Errors for JVM threads, heap/GC, HikariCP pools, and Redis connections.
- **Prometheus vs. Alternatives:** Pull-based scraping (`/actuator/prometheus`) with Micrometer vs. push-based OTLP metrics / CloudWatch / Datadog.
- **Dashboards & Alerting:** Grafana PromQL queries (`rate()`, `histogram_quantile()`) + Alertmanager routing.
- **Tracing & Correlation:** OpenTelemetry context propagation (`traceparent` / W3C trace context across WebFlux HTTP -> gRPC metadata -> JDBC) and structured JSON logs (`traceId`, `spanId`, `requestId`, route, status, duration—never logging raw JWTs or passwords).

### Step 3 — Apply in This Project
- [ ] Add `micrometer-registry-prometheus` across `api-gateway`, `profile-service`, `expense-service`, and `eureka-service`, exposing `/actuator/prometheus`.
- [ ] Add **Prometheus** and **Grafana** services to local `compose.yaml` (or a `compose.observability.yml` profile).
- [ ] Build Grafana dashboards specifically monitoring the **Phase A/B resilience controls**:
  - **Rejected requests:** HTTP `429 Too Many Requests` counter by route, IP/user key, and limiter type (Redis `RequestRateLimiter` vs. Resilience4j `Bulkhead`/`RateLimiter`).
  - **Circuit breaker states & transitions:** `resilience4j_circuitbreaker_state` (`CLOSED`, `OPEN`, `HALF_OPEN`), failure rate, slow call rate, and `resilience4j_circuitbreaker_not_permitted_calls_total` for `profile-service` and `expense-service`.
  - **Latency & downstream failures:** P50/P95/P99 HTTP gateway latency, gRPC client/server RPC duration histograms, `DEADLINE_EXCEEDED` / `UNAVAILABLE` / `503` counts, HikariCP active/pending connections, and JVM GC/heap metrics.
- [ ] Add **Micrometer Tracing + OpenTelemetry** propagation from `api-gateway` WebFlux controllers -> `GrpcStubResolver` client interceptors -> `profile-service`/`expense-service` gRPC servers -> PostgreSQL.
- [ ] Add structured JSON logging and **Loki** log aggregation (correlated by `traceId`), plus **Alertmanager** rules (zero healthy instances, `5xx` ratio spike, P95 SLO breach, circuit breaker stuck `OPEN`, DB pool saturation, Flyway migration failure).

---

## Track 2 (Phase D) — Infrastructure as Code (`Not Started — 0%`)

**Priority:** P1/P2. **Estimated effort:** 20–40 engineering hours.

- [ ] Decide target cloud and compute unit (single VM/EC2 Compose vs. AWS ECS Fargate) before writing Terraform modules.
- [ ] Define VPC, public/private subnets, routing, security groups, Application Load Balancer (TLS termination), application compute, managed PostgreSQL (separate databases/owners for `profile-service` and `expense-service`), DNS, and ACM TLS certificates.
- [ ] Store runtime secrets (`JWT_SECRET`, DB credentials) in AWS Secrets Manager / SSM Parameter Store; configure remote Terraform state locking (S3 + DynamoDB or equivalent).
- [ ] Add **Checkov** IaC security scanning in CI and document destroy/recreate and state recovery procedures.

---

## Track 3 (Phase E) — Continuous Delivery & Rollback (`Not Started — 0%`)

**Priority:** P1/P2. **Estimated effort:** 10–20 engineering hours.

- [ ] Define `dev`, `staging`, and `prod` environments with immutable OCI image tags/digests and GitHub OIDC authentication (no long-lived cloud keys).
- [ ] Generate CycloneDX/Syft SBOMs and Cosign image provenance/signatures on release images.
- [ ] Run backward-compatible Flyway migrations as a pre-backup-protected release step (never blindly rolling back destructive DDL; use expand-and-contract + forward-fix SQL).
- [ ] Gate environment promotion on Actuator readiness + HTTP/gRPC smoke tests and implement automated rollback on health or smoke failure.

---

## Track 4 (Phase H, Part 1) — Learn & Apply Kubernetes Networking (`Not Started — Future, 0%`)

**Priority:** P2/P3. **Estimated effort:** 20–35 engineering hours. **Only after Tracks 1–3 or explicit scale/ops need.**

### Step 1 & 2 — Concepts & Toolset
- **Services & Service Discovery:** `ClusterIP`, `Headless` services (crucial for gRPC client-side load balancing!), `NodePort`, `LoadBalancer`, and CoreDNS (`<svc>.<ns>.svc.cluster.local`). Compare **Kubernetes DNS/Services vs. Eureka** (and decide to replace Eureka in K8s).
- **North–South Traffic:** Traditional `Ingress` vs. modern **Kubernetes Gateway API** (`GatewayClass`, `Gateway`, `HTTPRoute`, `GRPCRoute`) for L7 HTTP and HTTP/2 gRPC routing.
- **Zero-Trust East–West Security:** **NetworkPolicies** (default-deny ingress/egress + explicit allowlists).

### Step 3 — Apply in This Project
- [ ] Package Helm charts or Kustomize manifests for `api-gateway`, `profile-service`, `expense-service`, Redis, and PostgreSQL (or external managed RDS) with `PodDisruptionBudget`, resource requests/limits, liveness/readiness probes, and `terminationGracePeriodSeconds: 45` (matching `SHUTDOWN_TIMEOUT: 30s`).
- [ ] Replace or bypass Eureka with Kubernetes Services + headless gRPC services (`static://` / `dns:///` resolution in `GrpcStubResolver`).
- [ ] Configure **Gateway API** (`HTTPRoute` to `api-gateway`) or `Ingress` with TLS termination.
- [ ] Enforce **NetworkPolicies**:
  - Only Ingress/Gateway controller -> `api-gateway:8080`
  - Only `api-gateway` -> `profile-service:9091` and `expense-service:9092` (plus Redis `:6379`)
  - Only `profile-service` / `expense-service` -> PostgreSQL `:5432`
  - Block direct external or cross-service access to Postgres and internal HTTP ports (`8081`, `8082`).
- [ ] Add metric-driven HPA (HorizontalPodAutoscaler) and evaluate Argo CD for GitOps promotion.

---

## Track 5 (Phase H, Part 2) — Explore Envoy & Istio Service Mesh (`Not Started — Future, 0%`)

**Priority:** P3. **Estimated effort:** 15–25 engineering hours.

### Step 1 & 2 — Concepts & Toolset
- **Envoy Proxy Architecture:** Listeners, routes, clusters, endpoints, HTTP/2 multiplexing (why L7 Envoy load balancing matters for gRPC compared to K8s L4 `kube-proxy`!).
- **Istio Control Plane vs. Alternatives:** Istio (sidecar or Ambient mode) vs. Linkerd vs. Cilium Service Mesh; understanding overlap/conflicts between **application-level Resilience4j** and **mesh-level Envoy policies** (e.g., avoiding multiplicative retry storms!).

### Step 3 — Apply in This Project
- [ ] Spin up a small local Kubernetes cluster (`kind`, `k3d`, or `minikube`) and install Istio with sidecar injection on the `expense-tracker` namespace.
- [ ] **Strict mTLS:** Enforce `PeerAuthentication` (`STRICT`) so `api-gateway` <-> `profile-service` <-> `expense-service` gRPC traffic is automatically encrypted and mutually authenticated via SPIFFE identities without changing application Java code.
- [ ] **Traffic Splitting (Canary):** Deploy `expense-service` `v1` and `v2` subsets and use `VirtualService` / `DestinationRule` (or Gateway API weights) to shift traffic (`90%` / `10%` -> `100%`).
- [ ] **Mesh Retries & Timeouts:** Configure Envoy per-try timeouts and idempotent retries on read routes (`GET` / read RPCs) and compare against Resilience4j retries in `api-gateway`.
- [ ] **Fault Injection:** Inject HTTP/gRPC `abort` (`503`/`UNAVAILABLE`) and `delay` faults against `expense-service` via Istio `VirtualService` to verify `api-gateway` Resilience4j circuit breakers, timeouts, and Grafana alerts end-to-end.

---

## Future Verification & References

- **Observability:** Prometheus + Grafana + OpenTelemetry Java (`https://opentelemetry.io/docs/languages/java/`), Loki, Alertmanager.
- **IaC & CD:** Terraform (`https://developer.hashicorp.com/terraform/docs`), Checkov (`https://www.checkov.io/1.Welcome/Quick%20Start.html`), Cosign / CycloneDX.
- **Kubernetes & Service Mesh:** Kubernetes Networking & Gateway API (`https://gateway-api.sigs.k8s.io/`), Helm, Argo CD, Envoy (`https://www.envoyproxy.io/docs`), Istio (`https://istio.io/latest/docs/`).
