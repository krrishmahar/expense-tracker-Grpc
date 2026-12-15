# Expense Tracker DevOps Implementation Roadmap

## 1. Executive summary

This repository is an early-stage Java 21 / Spring microservices application. The
multi-module Maven reactor, shared Protobuf/gRPC contracts, Eureka server, one
implemented profile domain, and PostgreSQL Compose setup provide a useful
foundation, but it is not yet deployment-ready. The strongest immediate priorities
are to finish the application, establish repeatable builds and tests, add container
images and health checks, and add CI before considering cloud infrastructure or
Kubernetes.

The recommended path is:

1. Complete and harden `profile-service`, `expense-service`, and `api-gateway`.
2. Standardize configuration and database migrations.
3. Build minimal deployable Docker images and define Compose behavior for all services.
4. Add unit, integration, contract, and smoke tests plus GitHub Actions CI.
5. Deploy a small environment on a single host or managed container service.
6. Add observability and security gates.
7. Adopt Terraform and Kubernetes only when a production workload or team operating
   model justifies the additional complexity.

The repository should not move directly to Kubernetes or an expensive managed
architecture. Eureka is useful for the current local and single-host model, but
Kubernetes-native discovery should replace or bypass Eureka if the application is
deployed to Kubernetes.

## 2. Actual repository architecture

```mermaid
flowchart LR
    Client[Client or future web app] -->|HTTP/REST, planned| Gateway[api-gateway<br/>Spring Cloud Gateway]
    Gateway -->|planned REST-to-gRPC| Eureka[eureka-service<br/>Eureka Server :8761]
    Profile[profile-service<br/>HTTP :8081<br/>gRPC :9091] -->|register| Eureka
    Expense[expense-service<br/>planned] -->|register dependency| Eureka
    Gateway -. Eureka client .-> Eureka
    Profile -->|JDBC| ProfileDB[(PostgreSQL<br/>expense_tracker_profile_service)]
    Expense -->|planned JDBC| ExpenseDB[(PostgreSQL<br/>expense_tracker_expense_service)]
    Contracts[grpc-contracts<br/>Protobuf and Java stubs] -. dependency .-> Profile
    Contracts -. dependency .-> Expense
    Contracts -. dependency .-> Gateway
```

### Deployment and communication state

| Element | Implemented state | Evidence |
|---|---|---|
| Parent Maven reactor | Multi-module parent POM | [`pom.xml`](../pom.xml) |
| Eureka server | Running Spring Eureka server on `8761` | [`eureka-service/pom.xml`](../eureka-service/pom.xml), [`application.yml`](../eureka-service/src/main/resources/application.yml) |
| Eureka clients | Declared in profile, expense, and gateway POM/configuration | [`profile-service/pom.xml`](../profile-service/pom.xml), [`expense-service/pom.xml`](../expense-service/pom.xml), [`api-gateway/pom.xml`](../api-gateway/pom.xml) |
| API gateway | Spring WebFlux dependency and application class only; no routes or filters | [`api-gateway/pom.xml`](../api-gateway/pom.xml), [`application.properties`](../api-gateway/src/main/resources/application.properties), [`ApiGatewayApplication.java`](../api-gateway/src/main/java/com/krrish/expensetracker/api_gateway/ApiGatewayApplication.java) |
| Profile REST API | Register, login, current profile, and lookup endpoints | [`ProfileController.java`](../profile-service/src/main/java/com/krrish/expensetracker/profile_service/controller/ProfileController.java) |
| Profile gRPC | `Register`, `Login`, and `GetProfile` implemented | [`ProfileGrpcService.java`](../profile-service/src/main/java/com/krrish/expensetracker/profile_service/grpc/ProfileGrpcService.java), [`profile.proto`](../grpc-contracts/src/main/proto/profile.proto) |
| Expense service | Skeleton only; no entities, repositories, RPC implementation, or REST implementation | [`ExpenseServiceApplication.java`](../expense-service/src/main/java/com/krrish/expensetracker/expense_service/ExpenseServiceApplication.java), [`expense-service/pom.xml`](../expense-service/pom.xml) |
| Shared contracts | 17 unary expense/profile RPC definitions and generated stubs | [`expense.proto`](../grpc-contracts/src/main/proto/expense.proto), [`profile.proto`](../grpc-contracts/src/main/proto/profile.proto), [`crud/`](../grpc-contracts/src/main/proto/crud) |
| PostgreSQL | One Compose PostgreSQL instance with two databases | [`compose.yaml`](../compose.yaml), [`entrypoint.sh`](../entrypoint.sh) |
| Database migrations | Not implemented; profile uses `hibernate.ddl-auto=update` | [`profile-service/application.yml`](../profile-service/src/main/resources/application.yml) |
| Containers | PostgreSQL Compose only; no application Dockerfiles or `.dockerignore` | [`compose.yaml`](../compose.yaml) |
| CI/CD | No GitHub Actions, release, or deployment automation | No `.github/workflows` directory |
| IaC | No Terraform or other infrastructure as code | Repository-wide inspection |
| Observability | No Actuator, Micrometer, Prometheus, tracing, Loki, or correlation implementation found | POM and source scan |
| Tests | No tracked test source directory or test dependency | Module source and POM scan |

## 3. Module inventory

| Module | Type | Responsibility | Packaging | Key external dependencies |
|---|---|---|---|---|
| `expense-tracker-parent` | Reactor/POM library | Java 21 and dependency version management | `pom` | Spring Boot 3.5.16, Spring Cloud 2025.0.3, Spring gRPC 0.11.0 |
| `eureka-service` | Deployable service | Eureka registry | Executable JAR | Eureka Server |
| `api-gateway` | Deployable service | Public HTTP entry point and future authentication/routing | Executable JAR | WebFlux gateway, Eureka client, JJWT, gRPC contract/client |
| `profile-service` | Deployable service | User registration, login, profile lookup, JWT issuance | Executable JAR | PostgreSQL, JPA, Security, JJWT, Eureka, Spring gRPC |
| `expense-service` | Deployable service, not implemented | Categories, transactions, income, balance | Intended executable JAR | PostgreSQL, JPA, Security, JJWT, Eureka, Spring gRPC |
| `grpc-contracts` | Shared library | Protobuf schemas and generated Java/gRPC code | JAR | grpc-java, Protobuf, `protobuf-maven-plugin` |

The `grpc-contracts` module is a shared library. `eureka-service`, `api-gateway`,
`profile-service`, and `expense-service` are deployables. The parent POM is not
deployed as an application.

## 4. Current-state DevOps assessment

### Build and packaging

- Java 21 is standardized in the root POM and Maven modules.
- Maven 3.9.16 is configured through the Maven Wrapper.
- The root POM centralizes the Spring Boot, Spring Cloud, Spring gRPC, JJWT,
  Springdoc, gRPC, and Protobuf versions.
- The reactor order in the POM is `eureka-service`, `api-gateway`,
  `profile-service`, `expense-service`, and `grpc-contracts`; Maven can still
  resolve the contracts dependency through the reactor, but independent artifact
  publication and versioning are not configured.
- Spring Boot modules produce executable JARs. `grpc-contracts` produces a library
  JAR. No Docker build or reproducible image build exists.
- A static POM inspection shows no test dependency, test source, or quality plugin.

### Application and distributed systems

- `profile-service` exposes both REST on `8081` and gRPC on `9091`.
- Eureka registration is configured for profile and declared for the other services.
- No gateway routes or REST-to-gRPC facade exist, so externally reachable data-plane
  behavior is absent.
- `expense-service` has no implemented server, database model, or RPC code.
- There is no explicit gRPC deadline, retry policy, TLS configuration, health service,
  circuit breaker, bulkhead, or graceful-shutdown configuration.
- The Eureka configuration turns off health/logging behavior only partially; it does
  not provide application health endpoints.
- Profile JPA uses `open-in-view=false`, which is good, but `hibernate.ddl-auto=update`
  is unsuitable for controlled production schema evolution.

### Security

- Passwords are hashed with BCrypt.
- HTTP profile endpoints use stateless JWT security and Bearer authentication.
- JWT signing requires at least 32 bytes in `JwtService`.
- The default JWT secret in `application.yml` is a development secret and must never
  be reused outside local development.
- Database credentials default to `postgres/postgres`, and Compose exposes PostgreSQL
  on host port `5432`.
- `entrypoint.sh` creates users without passwords and its SQL does not clearly
  establish service-owned schema privileges.
- The profile REST endpoint `GET /api/v1/profiles/{email}` is authentication-protected,
  but access is not demonstrably ownership-constrained at the gateway or domain layer.
- No TLS, inter-service identity, network policy, secret manager, container signing,
  dependency policy, secret scanning, or image scanning is present.
- Eureka and gRPC ports are not declared in Docker or protected by a network perimeter.

### Database and startup readiness

- Compose initializes separate databases on first volume initialization.
- It has a PostgreSQL health check, but no application service health checks or
  startup dependency conditions.
- The named volume mount and initialization behavior must be validated against the
  selected PostgreSQL image version.
- Per-service database credentials and migrations are not separated from the root
  credentials.
- No backup, restore, retention, or disaster-recovery procedure is implemented.

### Operational readiness

- Eureka logging is disabled in the server configuration.
- Spring Boot Actuator is absent, so no standard liveness/readiness endpoints are
  available.
- Structured logging, request IDs, metrics, gRPC metrics, and distributed tracing
  are absent.
- Alerting and dashboards do not exist.
- There is no deployment rollback, smoke-test, or release-approval mechanism.

## 5. Architecture and deployment diagrams

### Current module dependencies

```mermaid
flowchart TB
    Root[expense-tracker-parent] --> Eureka[eureka-service]
    Root --> Gateway[api-gateway]
    Root --> Profile[profile-service]
    Root --> Expense[expense-service]
    Root --> Contracts[grpc-contracts]
    Gateway -.-> Contracts
    Profile -.-> Contracts
    Expense -.-> Contracts
```

### Recommended local/learning deployment

```mermaid
flowchart LR
    Dev[Developer] --> Compose[Docker Compose]
    Compose --> Eureka[eureka-server]
    Compose --> Profile[profile-service]
    Compose --> Expense[expense-service]
    Compose --> Gateway[api-gateway]
    Compose --> PG[(PostgreSQL volumes)]
    Gateway --> Eureka
    Profile --> Eureka
    Expense --> Eureka
    Gateway -->|HTTPS external / HTTP-2 internal| Profile
    Gateway -->|HTTP-2 gRPC| Expense
    Profile --> PG
    Expense --> PG
```

Compose should include application containers only after Dockerfiles and health
endpoints exist. The first target is local parity, not cloud parity.

### Recommended small-cloud deployment

```mermaid
flowchart LR
    Client[Client] -->|TLS HTTPS| LB[Load balancer]
    LB --> Gateway[api-gateway instances]
    Gateway -->|private network / HTTP-2| Profile[profile-service instances]
    Gateway -->|private network / HTTP-2| Expense[expense-service instances]
    Profile --> DB[(Managed or separate PostgreSQL)]
    Expense --> DB
    Gateway --> Secrets[Secrets manager]
    Profile --> Secrets
    Expense --> Secrets
    Gateway --> Monitoring[Metrics and logs]
    Profile --> Monitoring
    Expense --> Monitoring
```

Eureka should be optional in this topology. Prefer platform-native service discovery
for a Kubernetes deployment; retain Eureka for local/Compose and a non-Kubernetes
VM deployment only while it adds value.

## 6. Identified gaps and risks

| Priority | Finding | Evidence | Operational impact | Recommendation |
|---|---|---|---|---|
| P0 | Profile, gateway, and expense services are not all implemented | Profile is implemented; gateway and expense are skeletons | Roadmap cannot be production-deployed | Complete feature behavior and integration tests before infrastructure |
| P0 | No application tests or test sources | POM scan and `git ls-files '*src/test*'` | Regressions cannot be detected | Add unit, integration, and gRPC/REST contract tests |
| P0 | Default development secrets and database credentials | [`application.yml`](../profile-service/src/main/resources/application.yml), [`compose.yaml`](../compose.yaml) | Credential leakage and insecure deployments | Require environment injection and external secret storage |
| P0 | No database migration mechanism | Profile uses `ddl-auto=update` | Schema drift and unsafe upgrades | Add Flyway; set `validate` for deployments |
| P0 | No application health/readiness endpoints | No Actuator dependency/configuration | Load balancers and orchestrators cannot determine readiness | Add Actuator health groups and gRPC health |
| P0 | No containerization for deployable services | No Dockerfiles; Compose contains PostgreSQL only | Builds are not environment-independent | Add one minimal image per deployable |
| P0 | No CI/CD | No `.github/workflows` | No repeatable build, test, or release gate | Add GitHub Actions Maven matrix and artifact packaging |
| P1 | No gateway routes or authentication enforcement | [`application.properties`](../api-gateway/src/main/resources/application.properties) | Public entry point is absent | Implement routes, JWT validation, limits, and forwarding |
| P1 | gRPC is not protected with deadlines/retries/TLS | POM and source scan | Calls can hang or fail insecurely | Define bounded deadlines, retry-safe methods, plaintext for local only, TLS in deployed environments |
| P1 | Eureka does not replace orchestration discovery | Eureka server and clients are separate processes | Extra moving part and split-brain concerns outside Kubernetes | Decide by target environment; in Kubernetes prefer native DNS/Services |
| P1 | No structured logging/correlation | Source/POM scan | Difficult incident diagnosis | Add JSON logs and correlation IDs |
| P1 | No observability stack | No Actuator/Micrometer/OpenTelemetry dependencies | No SLOs or actionable alerts | Add JVM, HTTP, gRPC, DB, and discovery metrics plus tracing |
| P1 | DB initialization users lack explicit passwords/schema ownership | [`entrypoint.sh`](../entrypoint.sh) | Possible startup/JPA permission failures | Provision password-bearing service roles and owner/schema privileges |
| P1 | Public profile lookup by email | [`ProfileController.java`](../profile-service/src/main/java/com/krrish/expensetracker/profile_service/controller/ProfileController.java) | Cross-user profile enumeration | Require ownership checks and hide private fields |
| P2 | No build artifact publication | Root POM has SNAPSHOT coordinates only | Independent deploy/release is hard | Publish versioned module images and contract JARs |
| P2 | No SBOM/signing/provenance | No CI or container build | Software supply chain not verifiable | Generate SBOM and provenance, sign release images |
| P2 | No backup/restore strategy | Compose named PostgreSQL volume only | Data loss risk | Add tested backup/restore and retention policy |
| P3 | Kubernetes/Helm/IaC not present | Repository-wide inspection | Premature adoption would add complexity | Wait until scale or operations justify it |

## 7. Recommended target architecture

The target for this project is a small, independently deployable microservices
platform:

- Public HTTPS terminates at a cloud load balancer or gateway.
- `api-gateway` validates JWTs and applies route-level authorization, rate limits,
  request limits, and error mapping.
- `profile-service` remains the authentication and profile authority.
- `expense-service` owns expense categories, transactions, and income/balance data.
- Profile and expense use separate PostgreSQL databases and Flyway migrations.
- gRPC remains internal and uses HTTP/2. Local Compose can use plaintext gRPC for
  learning, while deployed environments require TLS and explicit trust configuration.
- Eureka remains in local/VM Compose if the team wants to learn it. It is removed
  or disabled as a business dependency for Kubernetes deployments.
- OpenTelemetry produces traces and metrics; Prometheus/Grafana provide JVM and
  application metrics, Loki provides logs, and alerts route through Alertmanager.

## 8. Technology choices and alternatives

| Choice | Recommended use | Alternative | Decision |
|---|---|---|---|
| Maven Wrapper | Required now | System Maven or Gradle | Retain; add CI and `.mvn/maven.config` |
| Docker | Required after application completion | Native JAR deployment | Adopt multi-stage app images |
| Docker Compose | Local development and small single-host learning | Kubernetes | Retain for development; not production HA |
| GitHub Actions | Required CI/CD | Jenkins or GitLab CI | Adopt for this GitHub repository |
| Flyway | Required database migrations | Liquibase | Start with Flyway per service |
| PostgreSQL | Required by current architecture | Separate managed DB or no change | Retain; one database per service |
| Eureka | Local/VM learning and discovery | Kubernetes DNS or Consul | Retain locally; reassess in Kubernetes |
| Spring Cloud Gateway | Public HTTP entry point | nginx or Traefik alone | Retain as application-aware gateway |
| Spring gRPC | Internal service contracts | REST or raw gRPC | Retain for learning and contract-first communication |
| OpenTelemetry | Tracing and portable telemetry | Micrometer-only tracing | Adopt after metrics/logging baseline |
| Prometheus + Grafana | Metrics and dashboards | Cloud-native metrics | Start as a learning stack |
| Loki | Log aggregation | Cloud log service | Add only after structured logs exist |
| Alertmanager | Alert routing | Direct provider alerts | Add after actionable Prometheus rules exist |
| Terraform | Cloud IaC | Manual console setup or Pulumi | Adopt for managed/stable cloud stage |
| AWS ECS or EC2 | Small production candidate | EKS or Docker Compose VM | Prefer lower-complexity ECS/EC2 first |
| Kubernetes + Helm | Future orchestration | ECS or VM | Future only after scale/team need |
| Argo CD | Future GitOps | GitHub Actions deployment | Future only with Kubernetes |

Avoid installing an observability platform, service mesh, Kubernetes, or Terraform
until the prerequisite build, test, container, and security work is stable.

## 9. Complete phased roadmap

### Phase A — Development and build standardization

**Priority:** P0/P1. **Effort:** 8-12 engineering hours. **Must have**

Tasks:

- Confirm Java 21 and Maven Wrapper behavior in CI.
- Remove module-specific version drift and add an explicit toolchain.
- Use one Maven reactor command and one module-specific artifact name per deployable.
- Add `spring-boot-starter-test` for every module that has tests.
- Add unit tests for `JwtService`, registration/login, validation, and exception mapping.
- Add Flyway dependencies and migration directories.
- Replace `ddl-auto=update` with Flyway or `validate`.
- Externalize database, Eureka, JWT, and gRPC settings to environment variables.
- Establish a rule that default secrets are only valid for local profiles.
- Document local startup, ports, and required environment variables.

Concepts:

- Maven reactor and dependency mediation.
- Executable JAR versus shared library packaging.
- Configuration precedence and environment separation.
- Idempotent migrations and backward-compatible schema changes.

Validation:

- `./mvnw test` executes and reports tests for all modules.
- `./mvnw package -pl ... -am` produces independent deployables.
- An environment startup fails clearly when required secrets are absent.
- Flyway applies cleanly to a new database and validates existing schema.

Acceptance criteria:

- Zero test dependencies missing.
- One documented Java 21 toolchain.
- No JWT/database defaults in production profile.
- Every migration is repeatable and backward/forward reviewable.

Deliverable: build profile and local-development documentation.

**Risks:** Maven/Spring version drift. **Mitigation:** centralize and lock versions.

### Phase B — Containerization

**Priority:** P0. **Effort:** 10-16 engineering hours. **Must have**

Tasks:

- Create a multi-stage Dockerfile for each deployable.
- Run application images as non-root.
- Use a minimal JRE 21 runtime image.
- Configure JVM container memory and startup options.
- Add an explicit image label/tag strategy.
- Add application health endpoints and Docker Compose health checks.
- Update Compose for Eureka, profile, expense, gateway, and PostgreSQL.
- Add startup conditions and readiness dependencies.
- Persist only PostgreSQL data in a named volume.
- Add `.dockerignore` and avoid secret-bearing build context.

Concepts:

- OCI layers and image cache.
- Non-root execution and capability minimization.
- JVM ergonomics in containers.
- Health checks, readiness, and startup dependency.

Validation:

- Each image starts without host Java or Maven.
- `docker compose up` reaches healthy states with no manual restarts.
- Containers do not run as root.
- gRPC and HTTP ports are reachable only on intended networks.

Acceptance criteria:

- Five deployable modules have no ambiguity (four deployable applications plus the
  Eureka registry); one image per deployable application.
- Application health endpoints pass in Compose.
- Compose fails fast for missing required secrets.

Deliverable: Dockerfiles, Compose service definitions, and container runbook.

**Risks:** Host port conflicts and image bloat. **Mitigation:** health conditions,
network aliases, and JRE-slim/distroless-family image evaluation.

### Phase C — CI

**Priority:** P0/P1. **Effort:** 8-12 engineering hours. **Must have**

Tasks:

- Add GitHub Actions for pull requests and protected branch pushes.
- Use Maven Wrapper and Java 21 with dependency cache.
- Run compile, unit tests, integration tests, and package.
- Build each deployable image.
- Run image and filesystem dependency scans.
- Add Gitleaks secret detection and Dependabot.
- Publish test reports and Maven logs.
- Add contract compatibility testing for Protobuf changes.
- Add artifact/SBOM publication only after repository policy is selected.

Concepts:

- Immutable CI artifacts.
- Least-privilege workflow permissions.
- Build caching and matrix strategy.
- Supply-chain provenance.

Validation:

- A known failing test and a high-confidence secret sample stop the pipeline.
- Pull requests cannot merge without required checks.
- CI artifacts are versioned and reproducible.

Acceptance criteria:

- Pull request and main pushes use the same build path.
- No application test suite is silently skipped.
- `grpc-contracts` changes trigger dependent module builds.
- CI does not expose secrets in logs.

Deliverable: `.github/workflows/*.yml`, test reports, and CI badge/runbook.

**Risks:** Too-wide first pipeline or flaky integration tests. **Mitigation:** start
with deterministic unit and Docker Compose smoke stages.

### Phase D — Infrastructure as Code

**Priority:** P1/P2. **Effort:** 20-40 engineering hours. **Should have**

Tasks:

- Decide target cloud and deployment unit before Terraform modules.
- Define VPC, public/private subnets, routing, security groups, load balancer,
  application compute, PostgreSQL, DNS, and certificate resources.
- Store secrets in a managed secrets service.
- Configure remote state and locking.
- Use separate environments and minimum IAM privileges.
- Add Checkov or equivalent IaC scanning.
- Plan rollback and state recovery.

Cloud comparison:

- **Single EC2/VM plus Docker Compose:** lowest cost and complexity; suitable for
  a learning/demo deployment and one instance. No high availability.
- **AWS ECS with Fargate or EC2:** better operations and scaling without Kubernetes
  control-plane overhead; suitable for this application if managed container
  scheduling is desired.
- **AWS EKS:** largest operational burden and cost; future-only until scale or team
  operations justify it.

Concepts:

- Subnet topology and security boundaries.
- State, drift, and disaster recovery.
- Identity and least privilege.
- Managed database backup and maintenance.

Validation:

- `terraform plan` is deterministic and reviewed.
- IaC test environment can be created and destroyed intentionally.
- Security groups expose only required ports.
- Remote state is encrypted and protected.

Acceptance criteria:

- Infrastructure is reproducible.
- State locking and encrypted state are enabled.
- Public endpoints use TLS.
- Database is not publicly reachable.

Deliverable: Terraform modules, environment variables, architecture diagram, and
destroy/recreate procedure.

**Future decision:** AWS region, database strategy, domain, and budget.

### Phase E — Continuous delivery

**Priority:** P1/P2. **Effort:** 10-20 engineering hours. **Should have**

Tasks:

- Define development, staging, and production environments.
- Use immutable image tags and release tags.
- Inject configuration from secrets/configuration systems.
- Run migrations as a controlled, reviewed release step.
- Deploy gateway/profile/expense independently where contract compatibility allows.
- Add health verification and HTTP/gRPC smoke tests.
- Use rolling update or blue/green deployment based on target platform.
- Preserve database backup before migration.
- Require staged approvals for production.

Concepts:

- Immutable releases and backward-compatible database changes.
- Readiness gating and post-deploy verification.
- Rollback at application and schema levels.

Validation:

- A broken smoke test blocks promotion.
- A deployed artifact can be rolled back.
- Database migration failure leaves the release in a failed, visible state.

Acceptance criteria:

- Releasing commit `N+1` cannot silently deploy commit `N` configuration.
- Health and smoke tests pass before promotion.
- Rollback is documented and exercised.

Deliverable: environment promotion workflow and rollback playbook.

### Phase F — Observability

**Priority:** P1, with core metrics as P0 in production. **Effort:** 16-24 engineering hours.
**Should have**

Tasks:

- Add Spring Boot Actuator health, info, and metrics endpoints.
- Add liveness/readiness health groups.
- Export JVM, HTTP, HikariCP, JPA, PostgreSQL, Eureka, and gRPC metrics.
- Use Micrometer and OpenTelemetry for traces and metrics.
- Emit structured JSON logs with service, trace, and request IDs.
- Trace gateway, REST, gRPC, and database calls.
- Add Prometheus and Grafana for metrics and dashboards.
- Add Loki only after log schema/retention is defined.
- Configure Tempo or Jaeger only if trace storage and review are needed.
- Alert on startup failures, readiness, error rate, latency, DB pool saturation,
  gRPC failures, Eureka instances, and disk capacity.

Concepts:

- RED and USE metrics.
- Percentiles, SLO, and error budgets.
- Context propagation across HTTP and gRPC.
- Cardinality and metric retention.

Validation:

- Inject a failure and confirm service, trace, and log correlation.
- Dashboards show JVM, HTTP/gRPC, database, and instance health.
- Alerts fire and self-heal or resolve correctly.

Acceptance criteria:

- Every deployable exposes health and metrics.
- A request can be traced by one correlation ID.
- Alerts include runbook links and avoid meaningless duplicate alerts.

Deliverable: dashboards, alert rules, runbooks, and telemetry configuration.

### Phase G — DevSecOps

**Priority:** P0/P1. **Effort:** 12-20 engineering hours. **Must/Should have**

Avoid redundant tools:

- Gitleaks for secret detection.
- Trivy for image/filesystem vulnerability and misconfiguration scanning.
- Semgrep or OWASP Dependency-Check for code/dependency policy; choose one first.
- Dependabot for dependency update pull requests.
- Checkov for Terraform IaC, and avoid duplicate general IaC scanning initially.

Tasks:

- Pin base images and digest where practical.
- Add non-root, read-only-root where applicable, and drop Linux capabilities.
- Generate an SBOM and image provenance.
- Sign images only after a keyless or managed signing policy is selected.
- Scan PRs and releases; distinguish blocking versus advisory findings.
- Remove development credentials from all deployed environments.
- Add dependency and license policy.
- Protect workflow secrets and use GitHub OIDC for cloud access.
- Review Swagger exposure and authorization behavior.

Validation:

- The pipeline blocks known critical unapproved findings.
- Secret and dependency scanners do not produce unauthorized external uploads.
- Image provenance identifies source commit and build workflow.

Acceptance criteria:

- CI secrets are not persisted in logs/artifacts.
- Containers run with minimal privileges.
- Every image has an SBOM and vulnerability report.
- IaC and application changes pass policy scans.

Deliverable: security policy, scanner configuration, and exception process.

### Phase H — Orchestration and scaling

**Priority:** P2/P3. **Effort:** 30-60 engineering hours. **Future**

Tasks:

- Adopt Kubernetes only after the application, CI, observability, and IaC are stable.
- Use Helm for repeatable services or retain raw manifests initially.
- Define Deployments, Services, Ingress, Secrets/ConfigMaps, and network policies.
- Configure liveness/readiness probes and resource requests/limits.
- Configure HPA only after workload measurements.
- Add rolling update and PodDisruptionBudget policies.
- Replace Eureka with Kubernetes DNS/Services or run Eureka explicitly and document
  why it remains.
- Consider Argo CD only after Helm and promotion maturity.

Concepts:

- Reconciliation and desired state.
- Deployment, Service, Ingress, ConfigMap, Secret, HPA.
- Resource quotas and scheduling.
- Network policy and workload identity.

Validation:

- Pod restart, node loss, and scale-out scenarios are tested.
- Readiness prevents traffic before database and discovery readiness.
- Network policies block unintended east-west traffic.
- HPA is driven by application metrics, not guessed CPU only.

Acceptance criteria:

- No application needs hostnames or localhost discovery.
- Eureka is either deliberately retained or disabled.
- All traffic, secrets, and health behavior are documented.

Deliverable: Helm chart/manifests, network policy, scaling runbook, and staging
validation report.

## 10. Prioritized task breakdown

| ID | Task | Class | Priority | Effort | Depends on |
|---|---|---|---|---|---|
| 1 | Finish profile hardening and application tests | Must | P0 | 6-10h | None |
| 2 | Standardize Maven/Java/configuration | Must | P0 | 4-6h | 1 |
| 3 | Implement expense entities and gRPC/REST | Must | P0 | 30-50h | 1, 2 |
| 4 | Implement gateway routes and auth | Must | P0 | 12-20h | 1, 3 |
| 5 | Add Flyway and per-service migration strategy | Must | P0 | 8-12h | 3 |
| 6 | Add Actuator and gRPC health | Must | P0 | 6-10h | 3, 4 |
| 7 | Build application Dockerfiles and Compose | Must | P0 | 10-16h | 3, 4, 5, 6 |
| 8 | Add unit/integration/contract tests | Must | P0 | 20-30h | 1, 3, 4 |
| 9 | Add GitHub Actions CI | Must | P0 | 8-12h | 7, 8 |
| 10 | Add secret, dependency, and image scanning | Must | P1 | 6-10h | 7, 9 |
| 11 | Add metrics/logging/tracing baseline | Should | P1 | 16-24h | 6, 7 |
| 12 | Create deployment environment and runbooks | Should | P1 | 12-20h | 9, 10 |
| 13 | Add Terraform for a selected cloud | Should | P1/P2 | 20-40h | 12 |
| 14 | Set continuous delivery and rollback | Should | P1/P2 | 10-20h | 13 |
| 15 | Evaluate Kubernetes/HPA/Argo CD | Future | P3 | 30-60h | 11-14 and a demonstrated need |

## 11. Dependencies and sequencing

```mermaid
flowchart LR
    App[Application completion] --> Tests[Tests and migrations]
    Tests --> Health[Health and configuration]
    Health --> Docker[Container images]
    Docker --> CI[CI]
    Tests --> CI
    CI --> Security[Security gates]
    Health --> Observability[Observability]
    Security --> Deploy[Small deployment]
    Observability --> Deploy
    Deploy --> IaC[Terraform]
    IaC --> CD[Continuous delivery]
    CD --> Kubernetes[Future orchestration decision]
```

Do not begin cloud Terraform or Kubernetes until application behavior, migrations,
health endpoints, tests, and container packaging are stable.

## 12. Estimated effort and timeline

Calendar duration assumes focused work of roughly 8-12 engineering hours per week.
Actual elapsed time varies with implementation complexity.

| Stage | Active effort | Suggested calendar time |
|---|---:|---|
| Application completion and tests | 40-70h | 4-7 weeks |
| Docker and health behavior | 16-26h | 2-3 weeks |
| CI and security baseline | 14-22h | 2-3 weeks |
| Observability baseline | 16-24h | 2-3 weeks |
| Deployment and IaC | 30-60h | 3-6 weeks |
| Kubernetes evaluation/implementation | 30-60h | 3-6 weeks, future |

Realistic first deliverable: local full-stack Compose, CI, and tests in
approximately 8-12 active engineering weeks. Cloud and Kubernetes should follow
only after measurable application and operations needs exist.

## 13. Learning objectives

### Build and application engineering

- Understand Maven parent POM, BOM, reactor, and wrapper behavior.
- Understand executable JARs and shared contract JAR publication.
- Understand database migration compatibility and `ddl-auto` risk.

### Containers and local operations

- Understand OCI images, layer caching, health checks, and non-root execution.
- Understand JVM memory behavior in containers.
- Understand Compose networking, startup order, volumes, and secret injection.

### CI/CD

- Understand pull request gates, immutable artifacts, caching, and promotion.
- Understand CI permissions and cloud authentication.
- Understand supply-chain artifacts such as SBOM and provenance.

### gRPC and gateway

- Understand HTTP/2, unary RPC semantics, deadlines, cancellation, and retry safety.
- Understand TLS trust, load balancing, and health-aware discovery.
- Understand where JWT authentication belongs at the edge and downstream.

### Discovery

- Understand Eureka registration/heartbeat/eviction and stale endpoints.
- Compare Eureka against Kubernetes DNS and Services.
- Understand why discovery choice follows deployment topology.

### Observability

- Understand RED/USE metrics, histograms, cardinality, logs, and trace context.
- Understand SLOs and actionable alerting.

### Infrastructure and orchestration

- Understand network topology and state management.
- Understand Kubernetes reconciliation, health probes, resources, and scaling.
- Understand why Kubernetes may be unnecessary for a small system.

Evidence of understanding:

- Ability to explain a failed build or deployment from logs and metrics.
- Ability to create and recover a migration.
- Ability to roll back an application without losing database data.
- Ability to explain the Eureka/Kubernetes discovery trade-off.
- Ability to demonstrate an authenticated request through gateway to gRPC.

## 14. Acceptance criteria

- [ ] Every deployable has a reproducible build and explicit Java 21 runtime.
- [ ] No hard-coded production secret or database password remains.
- [ ] Profile, expense, and gateway behavior has test coverage.
- [ ] gRPC contracts are compatibility-tested.
- [ ] Each deployable has liveness/readiness and metrics.
- [ ] Compose has named, health-checked services and persistent database volumes.
- [ ] GitHub Actions runs tests, builds images, and enforces security gates.
- [ ] Database migrations are versioned and reversible or explicitly forward-safe.
- [ ] Deployment has a tested rollback procedure.
- [ ] Public traffic uses TLS.
- [ ] Internal gRPC uses HTTP/2 and TLS outside local development.
- [ ] Structured logs and trace IDs connect gateway to downstream calls.
- [ ] Kubernetes adoption is gated by written scale or operations evidence.

## 15. Testing and validation strategy

| Test level | Scope | Recommended tools |
|---|---|---|
| Unit | JWT, password, profile, domain, mapping | JUnit 5, Mockito |
| Slice | REST controllers, JPA repositories, security | Spring Boot test slices |
| Integration | PostgreSQL plus migrations | Testcontainers or isolated test database |
| gRPC | Server implementation and exception mapping | Spring gRPC test support and gRPC in-process/channel tests |
| Contract | `.proto` compatibility and generated API | Buf breaking-change check or an equivalent protobuf policy |
| Gateway | Route, authorization, rate limit, error mapping | Spring `WebTestClient` or integration container test |
| Container | Startup, health, non-root, image scan | Docker Compose and Trivy |
| Smoke | Register/login/profile/expense end-to-end | HTTP script or test client |
| Resilience | DB stop, instance restart, service discovery failure | Planned chaos/failure test |

The first test should prove profile registration/login and profile lookup across
REST and gRPC. The next should prove gateway routing and expense CRUD. A contract
break must fail CI before a merge.

## 16. Security checklist

- [ ] Remove fallback JWT and database credentials from production.
- [ ] Rotate JWT signing keys through a managed secret store.
- [ ] Use separate database users with least-privilege ownership.
- [ ] Store passwords with BCrypt and enforce stronger password policy after product decisions.
- [ ] Add ownership checks to profile and expense operations.
- [ ] Protect Swagger endpoints outside development.
- [ ] Add gateway rate limiting and request size limits.
- [ ] Enforce security headers and CORS allowlists.
- [ ] Use TLS for public HTTPS and deployed gRPC.
- [ ] Authenticate service-to-service gRPC where supported and network policies are insufficient.
- [ ] Run containers as non-root with read-only filesystems where possible.
- [ ] Scan dependencies, images, source, and Terraform.
- [ ] Generate SBOM and provenance.
- [ ] Use OIDC instead of stored cloud keys.
- [ ] Avoid logging raw passwords, JWTs, and database credentials.
- [ ] Add secret scanning and merge protection.
- [ ] Define vulnerability severity and exception policy.

## 17. Observability strategy

### Minimum baseline

- Spring Boot Actuator liveness/readiness.
- Micrometer JVM, HTTP, database pool, and gRPC metrics.
- Structured logs with timestamp, service, level, trace ID, request ID, status,
  route/method, duration, and sanitized error context.
- OpenTelemetry HTTP/gRPC trace propagation.
- Eureka instance metrics if Eureka remains enabled.

### Useful dashboards

- Request throughput, error rate, and latency by gateway route.
- JVM heap, threads, GC, CPU, and process uptime.
- HikariCP usage and database availability.
- gRPC request rate, status codes, and latency.
- Eureka instance count and registration/eviction events.
- Container restarts, resource usage, and disk capacity.

### Initial alerts

- No healthy instances for a deployable.
- Readiness or liveness failure for more than 5 minutes.
- HTTP/gRPC 5xx ratio above an environment-specific threshold.
- P95 latency above an agreed SLO.
- Database connection pool saturation.
- Dependency resolution or migration failure.

Prometheus + Grafana are justified for this learning project when Actuator metrics
exist. Loki is justified after structured log adoption. Tempo or Jaeger becomes
justified when cross-service latency debugging is needed. Alertmanager should be
added before creating many ad hoc dashboard alerts.

## 18. Deployment and rollback strategy

1. Build immutable JAR and OCI images in CI.
2. Scan source, dependencies, image, and IaC.
3. Publish versioned artifacts and SBOM.
4. Deploy a database migration in a backward-compatible phase.
5. Roll out application instances with readiness gates.
6. Run HTTP and gRPC smoke tests.
7. Gradually promote or shift traffic.
8. Roll back application image on health or smoke failure.
9. Do not blindly roll back a migration. Prepare forward-fix or compatible
   rollback SQL where the migration permits it.

Database migrations must be backward compatible for rolling deployments. Avoid
dropping columns or renaming fields in the same release that removes old application
compatibility.

## 19. Official documentation references

- Maven Multi-Module Builds: https://maven.apache.org/guides/mini/guide-multiple-modules.html
- Maven Wrapper: https://maven.apache.org/wrapper/
- Spring Boot Actuator: https://docs.spring.io/spring-boot/reference/actuator/endpoints.html
- Spring Cloud Gateway: https://docs.spring.io/spring-cloud-gateway/reference/
- Spring Cloud Netflix/Eureka overview: https://docs.spring.io/spring-cloud-netflix/reference/spring-cloud-netflix.html
- Spring gRPC: https://docs.spring.io/spring-grpc/reference/
- gRPC health checking: https://grpc.io/docs/guides/health-checking/
- Docker multi-stage builds: https://docs.docker.com/build/building/multi-stage/
- Docker Compose: https://docs.docker.com/compose/
- PostgreSQL Docker image: https://hub.docker.com/_/postgres
- Flyway: https://documentation.red-gate.com/fd
- GitHub Actions: https://docs.github.com/en/actions
- Dependabot: https://docs.github.com/en/code-security/dependabot
- Gitleaks: https://github.com/gitleaks/gitleaks
- Trivy: https://trivy.dev/
- Semgrep: https://semgrep.dev/docs/
- OWASP Dependency-Check: https://owasp.org/www-project-dependency-check/
- Checkov: https://www.checkov.io/1.Welcome/Quick%20Start.html
- Terraform: https://developer.hashicorp.com/terraform/docs
- Prometheus: https://prometheus.io/docs/
- Grafana: https://grafana.com/docs/grafana/latest/
- Grafana Loki: https://grafana.com/docs/loki/latest/
- OpenTelemetry Java: https://opentelemetry.io/docs/languages/java/
- Kubernetes: https://kubernetes.io/docs/home/
- Helm: https://helm.sh/docs/
- Argo CD: https://argo-cd.readthedocs.io/en/stable/

## 20. Definition of done

The DevOps roadmap is complete for the current repository only when:

- [ ] This assessment is based on actual source and POM evidence.
- [ ] Every deployable and library module is documented.
- [ ] HTTP, gRPC, Eureka, database, and gateway paths are represented.
- [ ] The application is feature-complete enough to have deployable behavior.
- [ ] Tests and migrations pass in CI.
- [ ] Deployable containers are reproducible and non-root.
- [ ] Compose, CI, observability, and security baseline are implemented.
- [ ] Secrets and database credentials are externalized.
- [ ] A small deployment and rollback are demonstrated.
- [ ] Infrastructure decisions are recorded with cost and complexity trade-offs.
- [ ] Kubernetes is adopted only if the H stage is justified.
- [ ] No roadmap implementation is silently started in this assessment task.
