# Expense Tracker Future Plan (Observability, Cloud IaC, CD, Kubernetes & Service Mesh)

This document holds the **deferred / future phases** moved out of [PLAN.md](PLAN.md) so the active roadmap stays focused on remaining **Phase G hardening** (SonarCloud Automatic Analysis toggle, CORS/security headers/body size caps, gRPC TLS, audit logging, `SECURITY.md`, and the Spring Boot 4.x upgrade).

Completed active milestones already include **Phase A/B**, **4-tier Redis rate limiting & Resilience4j**, **EdDSA JWKS rotation**, **Phase C (CI unit/IT, Buf, Compose smoke)**, **Prometheus/Grafana overlay + k6 perf suite**, and **Trivy (with `.trivyignore`), CodeQL, Gitleaks, Dependabot**.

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

## Track 1 (Phase F) — Learn & Apply Observability (`In Progress — ~60%`)

**Priority:** P1. **Remaining estimated effort:** 8–12 engineering hours.

### Already in place (from active baseline)
- Spring Boot Actuator `health` (`livenessstate`, `readinessstate`), `info`, `metrics`, and **`prometheus`** (`/actuator/prometheus` via `micrometer-registry-prometheus`) exposed across all 4 deployables (`eureka-service`, `api-gateway`, `profile-service`, `expense-service`).
- Spring gRPC health service enabled on `profile-service` and `expense-service`.
- Optional **Prometheus (`prom/prometheus:v3.2.1`) + Grafana (`grafana/grafana:11.5.2`)** overlay in [`observability/compose.observability.yml`](../observability/compose.observability.yml) with provisioned datasource, [`expense-tracker.json`](../observability/grafana/dashboards/expense-tracker.json) dashboard, and [`promql-examples.md`](../observability/promql-examples.md).
- **k6** performance suite in [`perf/`](../perf) (baseline, load, stress, spike, endurance, scalability, rate-limit, gRPC load, E2E) with documented results.

### Step 1 & 2 — Concepts & Toolset
- **Metrics (RED / USE):** Rate, Errors, Duration for HTTP/gRPC endpoints; Utilization, Saturation, Errors for JVM threads, heap/GC, HikariCP pools, and Redis connections.
- **Prometheus vs. Alternatives:** Pull-based scraping (`/actuator/prometheus`) with Micrometer vs. push-based OTLP metrics / CloudWatch / Datadog.
- **Dashboards & Alerting:** Grafana PromQL queries (`rate()`, `histogram_quantile()`) + Alertmanager routing.
- **Tracing & Correlation:** OpenTelemetry context propagation (`traceparent` / W3C trace context across WebFlux HTTP -> gRPC metadata -> JDBC) and structured JSON logs (`traceId`, `spanId`, `requestId`, route, status, duration—never logging raw JWTs or passwords).

### Step 3 — Apply in This Project
- [x] Add `micrometer-registry-prometheus` across `api-gateway`, `profile-service`, `expense-service`, and `eureka-service`, exposing `/actuator/prometheus`.
- [x] Add **Prometheus** and **Grafana** services via [`observability/compose.observability.yml`](../observability/compose.observability.yml).
- [x] Build initial Grafana dashboard ([`expense-tracker.json`](../observability/grafana/dashboards/expense-tracker.json)) and PromQL reference ([`promql-examples.md`](../observability/promql-examples.md)).
- [ ] Expand Grafana alerts/panels for rejected `429` requests by tier/key, Resilience4j circuit breaker state transitions (`resilience4j_circuitbreaker_state`), gRPC `DEADLINE_EXCEEDED`/`UNAVAILABLE`, HikariCP saturation, and JVM GC/heap.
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

## Track 3 (Phase E) — Continuous Delivery & Rollback (`Started — ~25%`)

**Priority:** P1/P2. **Estimated effort:** 8–16 engineering hours.

- [x] Generate CycloneDX SBOM artifacts in CI ([`.github/workflows/security.yml`](../.github/workflows/security.yml)) and publish Trivy-scanned Docker Hub images (`docker.io/krrishmahar/<service>:{e0f96fe,latest}`).
- [ ] Automate Docker Hub image build/scan/push in GitHub Actions (using `DOCKERHUB_USERNAME` / `DOCKERHUB_TOKEN` secrets) on `main`/release tags.
- [ ] Define `dev`, `staging`, and `prod` environments with immutable OCI image tags/digests and GitHub OIDC authentication (no long-lived cloud keys).
- [ ] Add Cosign image provenance/signatures on release images.
- [ ] Run backward-compatible Flyway migrations as a pre-backup-protected release step (never blindly rolling back destructive DDL; use expand-and-contract + forward-fix SQL).
- [ ] Gate environment promotion on Actuator readiness + HTTP/gRPC smoke tests and implement automated rollback on health or smoke failure.

## Track 0 (Prerequisite Maintenance) — Spring Boot 4.x Migration (Before `2027-06-30`)

**Priority:** P1 (scheduled before `.trivyignore` expiry). **Estimated effort:** 8–16 engineering hours.

- [ ] Upgrade Spring Boot `3.5.16` -> `4.x` (Spring Framework `7.0.9+`), Spring Cloud, Spring gRPC, and SpringDoc to obtain OSS fixes for `CVE-2026-47884`, `CVE-2026-47890`, and `CVE-2026-47892` (`6.2.20` is commercial-only).
- [ ] Remove the temporary suppressions from [`.trivyignore`](../.trivyignore) and verify CI Trivy scans pass cleanly with zero ignored Spring CVEs.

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
