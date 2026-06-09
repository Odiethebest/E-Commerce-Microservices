# E-Commerce Microservices — A contract-first Java microservices system with a RabbitMQ async order pipeline and an optional quorum-replicated KV store

> Project classification: **Class A (Backend / Full-stack system)**. Rationale: the root is a multi-module Maven aggregator (`pom.xml`, Spring Boot 3.3.5), with 5 Java services under `services/`, an OpenAPI contract at `api/openapi.yaml`, Docker Compose runtimes under `deploy/`, AWS provisioning under `infra/terraform/` (EC2 + ALB + Security Groups), and a CI pipeline at `.github/workflows/ci.yml`. There is **no** LLM / agent loop / tool calling / RAG / vector store code anywhere in the repo, so it is not Class B.

---

## Project Description

A Java microservices system for the core e-commerce flow. **Spring Boot 3.3.5 on Java 17** powers 5 independent services, decoupled by an **OpenAPI 3.0.3 contract with a generated Java SDK**; the checkout write path is fanned out asynchronously to a warehouse consumer through **RabbitMQ**. The repo also ships a standalone in-memory KV node (`kv-node`) that supports **both leader-follower and leaderless modes with configurable W/R quorum**, wired into shopping-cart as an opt-in snapshot backend behind the `APP_KV_ENABLED` feature flag. GitHub Actions CI runs Maven build, unit tests, Java/Shell/Terraform lint, `docker compose config` validation, shell-driven smoke/integration tests, and — notably — **OpenAPI backward-compatibility plus generated-SDK drift checks**.

## Individual Contributions vs. Team Coursework Origin

> This repo's code **originated** from two CS6650 team assignments — A3 (e-commerce microservices) and A4 (KV store) — where a 4-person team split into 4 Modules. The **current repo** is my solo post-course consolidation, simplification, contract-first rework, and refactor. Keeping the team vs. solo boundary explicit prevents resume claims from drifting. Source of truth: `~/Documents/Projects/CS6650/cs6650-assignments/assigement3/PROJECT_SUMMARY.md`, `assignment4/team-plan.md`, and `assignment4/report.md`.

- **A3 team (e-commerce microservices, 4 people)**:
  - Yunhong Huang (Module 1): `shopping-cart-service` + RabbitMQ publisher confirms
  - Qingyu Cheng (Module 2): `warehouse-consumer` multi-threaded consumer (`basicQos(1)` + manual ack)
  - Runxin Shao (Module 3): `credit-card-authorizer` (90% approval) + `bad-product-service` (50% error injection + always-200 `/health`)
  - **Ziqi Yang (me, Module 4)**: Terraform (VPC + public subnets + Security Groups + **ECS Fargate** services + **RabbitMQ NLB** + ALB **path-based listener rules** + **ATW (Automatic Target Weights)** weighting) + Docker Compose local orchestration + deployment / report
- **A4 team (5-node quorum-replicated KV, same 4 people)**:
  - Yunhong: load tester client, CSV output, stale-read detection
  - Qingyu: KV node core, leader-follower read/write paths, internal endpoints
  - Runxin: leaderless coordinator + unit tests
  - **Ziqi (me)**: infrastructure / deployment / report / final integration hardening — Terraform (5 × `t3.micro` KV nodes + 1 × `t3.micro` load tester + ALB), `deploy-aws.sh` / `run-aws-experiments.sh` deployment scripts, Security Group + Target Group tightening, `KvStore.putWithVersion` **version guard** (prevents out-of-order overwrites), **503 on quorum failure**, **follower write rejection**, load tester routing (writes → leader, reads → round-robin across all 5 nodes), separate compose files per topology, and the full **600 s × 32 threads × 16-config (≈ 2.1 M requests)** AWS experiment matrix and report
- **A2 / A1**: pair work with Runxin (load test client + OpenAPI-generated SDK / Echo service)
- **Current repo (solo post-course refactor)**:
  - Merged the two standalone A3 and A4 projects into one root Maven multi-module workspace, unified on Spring Boot 3.3.5 / Java 17
  - Replaced A3's original **ECS Fargate + RabbitMQ NLB + multi-rule ALB** with a docker-compose-first local runtime plus A4's **EC2 + ALB single stack** (smaller IaC, but loses the Fargate demo value — see ⚠️ section)
  - Introduced **OpenAPI as single source of truth + CI SDK regeneration + `git diff --exit-code` drift gate** + OpenAPI backward-compat script (not present in the original assignments)
  - Codified `failure-modes.md` and `service-conventions.md` for a unified error response schema
  - Wrote shell-driven integration tests that explicitly cover the KV-unreachable degradation path
  - Consolidated A3's good-product / bad-product service pair into a single service driven by `PRODUCT_SERVICE_ERROR_RATE` (rationale in `design-rationale-a2-a3-a4.md`)

## Architecture Diagram

```mermaid
flowchart TD
    Client[Client / Load Tester]
    LT[clients/load-tester<br/>HttpURLConnection threads]

    subgraph Core["Core Services (Spring Boot 3.3.5)"]
        SC[shopping-cart-service :8081<br/>ConcurrentHashMap cartStore<br/>idempotent checkout]
        CCA[credit-card-authorizer :8082<br/>configurable approval-rate]
        PROD[bad-product-service :8080<br/>PRODUCT_SERVICE_ERROR_RATE]
        WH[warehouse-consumer<br/>plain Java amqp-client 5.20<br/>10 worker threads]
    end

    subgraph MQ["Async Order Pipeline"]
        RMQ[(RabbitMQ 3.13<br/>warehouse_queue<br/>basicQos 1, manual ack)]
    end

    subgraph KV["Optional KV Cluster (services/kv-node)"]
        N1[node1 :8080]
        N2[node2 :8081]
        N3[node3 :8082]
        N4[node4 :8083]
        N5[node5 :8084]
    end

    subgraph Contract["Contract Layer"]
        OAS[api/openapi.yaml<br/>OpenAPI 3.0.3]
        SDK[clients/generated-client<br/>Jackson Java SDK]
    end

    subgraph Infra["AWS Infra (infra/terraform)"]
        EC2[5x EC2 KV nodes + load-tester EC2]
        ALB[Application Load Balancer<br/>HTTP :80 -> :8080]
        SG[Security Groups<br/>kv_nodes / load_tester / alb]
    end

    Client --> SC
    LT --> ALB
    LT --> N1
    OAS --> SDK
    SDK --> SC
    SC -->|HTTP retry x3<br/>exp backoff 100-500ms| CCA
    SC -->|optional snapshot<br/>RestTemplate retry| N1
    SC -->|publish on checkout<br/>5s ack timeout| RMQ
    RMQ -->|consume| WH
    N1 <-->|PUT /kv/internal<br/>leader -> followers| N2
    N1 <-->|leaderless peer mesh| N3
    N1 <-->|leaderless peer mesh| N4
    N1 <-->|leaderless peer mesh| N5
    ALB --> N1
    ALB --> N2
    ALB --> N3
    ALB --> N4
    ALB --> N5
    SG -.-> EC2
    EC2 -.-> N1
```

## Domain Knowledge (business domain + request lifecycle)

- **Domain**: shopping cart + credit-card authorization + downstream warehouse fulfillment. The product domain is intentionally implemented as `bad-product-service` with a configurable error-injection rate (`PRODUCT_SERVICE_ERROR_RATE`, default 0.5). Its `/health` endpoint always returns 200 — designed to test ALB / client behavior when health probes pass but the business endpoint returns 503.
- **Core checkout lifecycle**:
  1. `POST /shopping-cart` creates a cart, persisted into an in-memory `ConcurrentHashMap` keyed by `cartId`.
  2. `POST /shopping-carts/{cartId}/addItem` appends items.
  3. `POST /shopping-carts/{cartId}/checkout`:
     a. Calls `credit-card-authorizer` via the generated OpenAPI SDK, up to 3 retries with 100–500 ms exponential backoff; returns `APPROVED / DECLINED / INVALID_FORMAT`.
     b. On approval, publishes the order to RabbitMQ `warehouse_queue` and blocks on publisher confirms with a 5 s ack timeout → otherwise 503.
     c. A `completedCheckouts` map plus per-`cartId` `synchronized` lock keep checkout idempotent.
  4. `warehouse-consumer` (separate process, plain Java + `com.rabbitmq:amqp-client:5.20.0`) consumes with 10 worker threads, `basicQos(1)`, and ack-before-stats ordering. Aggregates land in `OrderStats` (`ConcurrentHashMap` + `AtomicInteger`); a JVM shutdown hook prints a summary.
- **Optional KV snapshot path**: when `APP_KV_ENABLED=true`, `shopping-cart-service` writes a cart snapshot to the KV cluster through `KvCartSnapshotStore` (RestTemplate + 50–250 ms exponential backoff). Failure degrades gracefully to in-memory only — explicitly covered by `tests/integration/run-compose-integration.sh`, which points the cart at an unreachable KV (`127.0.0.1:65535`) and asserts a "Failed to persist cart" log line while checkout still succeeds.

## Project Architecture

### a. Overall architecture

- **Style**: 5 independently deployable units + 1 optional in-memory KV service + an async message broker.
- **Backend stack**: Java 17 + Spring Boot 3.3.5 for `shopping-cart-service` / `credit-card-authorizer` / `bad-product-service` / `kv-node`. `warehouse-consumer` is **not on Spring** — plain Java + `com.rabbitmq:amqp-client:5.20.0` (`WarehouseConsumer.java` + `WorkerThread.java`).
- **Frontend**: none. The client side is `clients/load-tester` (Java + `HttpURLConnection`), exporting CSV metrics as `results_wr{writeRatio}_{threads}.csv`.
- **Persistence**: all in-process memory (`ConcurrentHashMap`). No relational DB. `kv-node`'s store is `KvStore` (`ConcurrentHashMap<String, KVEntry>`), with each key carrying a monotonically increasing integer `version`.
- **Contract**: `api/openapi.yaml` (OpenAPI 3.0.3) is the single source of truth → `clients/generated-client` produces a Jackson-based Java SDK, consumed by `shopping-cart-service` to call `credit-card-authorizer`.

### b. Inter-service communication

- **Sync HTTP**: `shopping-cart-service → credit-card-authorizer` via the generated OpenAPI SDK (`CreditCardAuthorizerClient.java`), wrapped with 3 retries and 100–500 ms exponential backoff.
- **Sync HTTP (optional)**: `shopping-cart-service → kv-node` through `KvCartSnapshotStore` (RestTemplate + 50–250 ms exponential backoff).
- **Async messaging**: `shopping-cart-service` publishes to RabbitMQ `warehouse_queue` after a successful checkout; `warehouse-consumer` consumes with multiple threads. The producer uses publisher confirms; a 5 s ack timeout converts to HTTP 503.
- **KV internal protocol**:
  - `PUT /kv` / `GET /kv` are the client entry points; `KVController` routes to `LeaderFollowerService` or `LeaderlessService`.
  - `PUT /kv/internal` / `GET /kv/internal` is the dedicated node-to-node replication channel.
  - `GET /local_read?key=...` bypasses quorum for direct local reads — also used as the ALB target group's health check path.

### c. Data access layer

- No ORM, no connection pool (there is no external DB).
- All KV reads/writes go through `KvStore` (`ConcurrentHashMap`); each key carries a monotonic integer `version`.
- In leaderless mode, `version` is used to order conflicting writes — reads pick the highest version.

### d. Security (authN / authZ)

- **Application-layer auth (Spring Security)**: each of the 4 Spring Boot services (shopping-cart / credit-card-authorizer / bad-product-service / kv-node) has its own `security/` package containing a `SecurityConfig` (built around `SecurityFilterChain`) plus an `ApiKeyOrJwtAuthenticationFilter` (extending `OncePerRequestFilter`), implementing exactly the `securitySchemes` declared in `api/openapi.yaml`:
  - **`X-API-Key` header**: compared against `app.auth.api-key` (env `APP_AUTH_API_KEY`)
  - **`Authorization: Bearer <jwt>`**: verified with `jjwt 0.12.6` (HS256), key sourced from `app.auth.jwt-secret` (env `APP_AUTH_JWT_SECRET`); on success the `subject` claim is set as the principal in `SecurityContextHolder`
  - **Either credential** is sufficient — matching the OR semantics of OpenAPI `security: - ApiKeyAuth: [] - BearerAuth: []`
  - **Feature flag `app.auth.enabled` defaults to `false`** (`SecurityConfig` falls through to `permitAll`), so existing docker-compose / CI / integration tests need zero changes; when enabled, `/health` is always permitted, and `kv-node` additionally permits `/local_read` (ALB health probe) and `/kv/internal/**` (node-to-node, network-isolated via Security Groups)
  - Tests: `ApiKeyOrJwtAuthenticationFilterTest` (5 cases: valid API key / valid JWT / no credentials / wrong API key / JWT signed with a different secret)
- **Transport layer**: RabbitMQ uses the default `guest/guest` credentials (local compose); `credit-card-authorizer` logs only the last 4 digits of the card.
- **Network layer**: Terraform defines 3 Security Groups (`kv_nodes_sg` / `load_tester_sg` / `alb_sg`) for port-level isolation; SSH/HTTP inbound CIDR is controlled by the `allowed_cidr_block` variable.

### e. Transactions / consistency

- **Idempotency**: checkout maintains a `completedCheckouts` map plus `synchronized(cartId.intern())` locking — repeated checkouts of the same `cartId` return the same result.
- **Messaging reliability**: producer-side publisher confirms with a 5 s ack timeout → 503; consumer-side `basicQos(1)` + manual ack-after-process, with ack issued before the in-memory stats update (`WorkerThread.java` mirrors the professor's `RecvMT.java` reference).
- **Distributed consistency (kv-node)**:
  - **Leader-follower** (default when `PEER_URLS` is empty): writes go to the leader only, then cascade serially to followers; per-node write delay of 200 ms × W (default W=5). Reads incur a 50 ms leader delay, then query R-1 followers and return the highest version. Followers reject client-facing writes.
  - **Leaderless** (when `PEER_URLS` is set): every node is a coordinator; defaults W=N=5, R=1; a write sleeps 50 ms locally then serially `PUT /kv/internal` to the 4 peers — **only returns after all peers ack**. Reads are local-only (50 ms delay).
  - The config layer is `ClusterProperties.java` with `@ConfigurationProperties`, supporting both YAML list and comma-separated env-string relaxed binding.

### f. Observability

- **Logging**: Spring Boot default logback. `credit-card-authorizer` attaches `traceId` to error responses; `bad-product-service` also attaches `traceId` on injected errors. `docs/runbooks/service-conventions.md` codifies the unified error response schema (`code / message / details / traceId / timestamp`).
- **Health**: every service exposes `/health` (canonical shape `{ status: "UP", service: "...", timestamp: "..." }`). `bad-product-service`'s `/health` is intentionally always 200, designed to exercise ALB probe behavior.
- **Monitoring**: no Prometheus / Grafana / OpenTelemetry integration in the repo (no `actuator/prometheus` dependency, no OTel SDK reference).
- **Tracing**: no distributed tracing (no Sleuth / OTel wiring); `traceId` is only an intra-service error-correlation field.

### g. Deployment

- **Local**: `deploy/docker-compose.yml` brings up RabbitMQ 3.13 (`rabbitmq:3.13-management-alpine`) plus the 4 core services with healthchecks (RabbitMQ uses `rabbitmq-diagnostics ping`) and `depends_on: condition: service_healthy` ordering; a named volume `rabbitmq-data` persists messages.
- **KV modes**: `docker-compose.kv.yml` brings up 5 KV nodes; overlays `docker-compose.leader-follower.yml` and `docker-compose.leaderless.yml` switch topology without changing the image.
- **Cloud**: `infra/terraform` provides one active stack: 5 × `aws_instance` (KV nodes, default `t3.micro`) + 1 × load-tester EC2; 1 × `aws_lb` (application) + `aws_lb_target_group` with health check path `/local_read?key=healthcheck` + `aws_lb_listener` (80 → target group); 3 × Security Group with 6 ingress rules; outputs include `leader_url`, `leaderless_alb_url`, `kv_node_public_ips`.
- **CI/CD**: `.github/workflows/ci.yml` runs a single `verify` job (ubuntu-latest, Temurin Java 17, Maven cache) that executes, in order: Maven build → unit tests → Java/Shell/Terraform lint → 3 compose configs validation → smoke (`tests/smoke/run-compose-modes.sh`) → integration (`tests/integration/run-compose-integration.sh`) → `terraform init -backend=false && validate` → OpenAPI lint + **backward-compat check** + **generated-SDK drift check** (`generate-sdk.sh` + `git diff --exit-code`).
- **Domain**: not configured in the repo (no Route53 or ACM resources); Terraform outputs the ALB DNS name.

### h. Other engineering highlights

- **Contract-first plus an SDK-drift gate**: OpenAPI is the single source of truth; CI regenerates the SDK and uses `git diff --exit-code` to detect drift, while `check-openapi-backward-compat.sh` separately guards backward compatibility.
- **Error injection through config, not code forks**: `bad-product-service` controls failure rate via `PRODUCT_SERVICE_ERROR_RATE` rather than maintaining good/bad service variants. This choice is explicitly documented in `docs/runbooks/design-rationale-a2-a3-a4.md`.
- **Failure modes as contract**: `docs/runbooks/failure-modes.md` enumerates deterministic error code mappings for each step of checkout (404 / 409 / 503 …), and `docs/runbooks/service-conventions.md` standardizes the error response schema.
- **Shell-driven integration tests**: `tests/integration/run-compose-integration.sh` covers not only the happy path (create cart → addItem → checkout → consumed from queue) but also a KV-degradation scenario (`APP_KV_ENABLED=true` with an unreachable endpoint `127.0.0.1:65535`, asserting via the "Failed to persist cart" log line that the cart still completes checkout). It also asserts on queue state via the RabbitMQ Management API (`:15672/api/queues/%2F/warehouse_queue`).
- **Single KV image, env-driven topology**: the same `cs6650/kv-node:latest` image switches between leader-follower and leaderless modes via `ROLE` / `FOLLOWER_URLS` / `PEER_URLS`; `@ConfigurationProperties` accepts both YAML list and comma-separated env-string forms.

## Resume Bullet Drafts

> Phrasing guidance: bullets 1, 2, 5 are "Module 4 + integration hardening on a team project" — use verbs like *Led / Owned / Designed and integrated*. Bullets 3, 4 are "solo refactor" — use *Refactored / Consolidated / Introduced*.

1. As **Module 4 owner** on a 4-person team project, deployed the e-commerce microservices stack to **AWS ECS Fargate** with **Terraform** — VPC + public subnets + Security Groups + Fargate services + **RabbitMQ NLB (5672 / 15672)** + ALB with **path-based listener rules** (`/product*` / `/shopping-carts*` / `/credit-card*`), and enabled **ATW (Automatic Target Weights) + anomaly mitigation** on the product target group to quarantine a 50%-error-injecting "bad product" instance away from healthy ones. Paired with a Docker Compose local runtime spinning up a 2-good + 1-bad product multi-instance topology.
2. As the **infrastructure / integration / deployment lead** on a 4-person team-built quorum KV store, deployed a **6-instance AWS topology** (5 × `t3.micro` KV nodes + 1 × `t3.micro` load tester + ALB) via Terraform and ran a **16 quorum configurations × 600 s × 32 concurrent threads ≈ 2.1 M-request** experiment matrix to quantify the consistency / latency / throughput tradeoff: **W=5/R=1** delivered 35–529 req/s throughput, p50 write latency 1006 ms / read 51 ms, near-zero stale reads; **W=1/R=5** cut write latency to 201 ms but stale-read ratio rose to **5.4%** at a 90% write workload; **W=3/R=3** sat in between. Integration-layer contributions I owned: `KvStore.putWithVersion` **version guard**, 503 on quorum failure, follower write rejection, and load-tester routing (writes → leader, reads → round-robin across all 5 nodes).
3. Post-course, **solo-refactored** the two team coursework repos (A3 e-commerce + A4 KV) into a single **Spring Boot 3.3.5 / Java 17 multi-module Maven workspace**: unified build entry-point, introduced **OpenAPI 3.0.3 as single source of truth + CI SDK-drift gate** (GitHub Actions runs `generate-sdk.sh` + `git diff --exit-code`) + **backward-compatibility check**, catching breaking API changes at PR time; codified a unified error response schema (`code / message / details / traceId / timestamp`) and a `failure-modes` contract document.
4. In the same refactor, eliminated the duplicated good-product / bad-product service variants — replaced with a single service driven by `PRODUCT_SERVICE_ERROR_RATE` (rationale documented in `design-rationale.md`); added shell-driven integration tests (`tests/integration/run-compose-integration.sh`) that explicitly cover the **KV-backend-unreachable degradation path** (pointing at `127.0.0.1:65535`, asserting via RabbitMQ Management API + log-pattern checks) so that opt-in KV adoption can never block the core checkout path.
5. Designed the async checkout pipeline and its integration hardening: `shopping-cart-service` publishes to RabbitMQ with **publisher confirms + 5 s ack timeout + 503 degradation**; `warehouse-consumer` consumes with **10 worker threads + `basicQos(1)` + manual ack-before-stats**; checkout idempotency comes from a `completedCheckouts` map plus per-`cartId` `synchronized` lock (note: the core `shopping-cart` and `warehouse-consumer` code was written by teammates; the async-reliability contract, error-code mapping, and KV degradation path are my Module 4 / integration additions).
6. **Closed the contract-vs-code gap on authentication**: implemented the OpenAPI-declared `ApiKeyAuth` + `BearerAuth` schemes across all 4 Spring Boot services using **Spring Security `SecurityFilterChain`** + a custom `OncePerRequestFilter` that accepts either `X-API-Key` or an **HS256 JWT Bearer** token (validated with `jjwt 0.12.6`, subject claim becomes the `SecurityContextHolder` principal). Gated by `app.auth.enabled` (default off) so existing docker-compose / CI / integration tests stay zero-change; 5 filter unit tests cover valid / missing / tampered credentials, and the full `mvn test` (60+ tests including the original KV consistency suite) passes.

## ⚠️ Items I (the author) need to confirm or fill in

> Items already closed in this round: (a) the OpenAPI security gap (previously ⚠️#5) is now implemented with Spring Security + jjwt — see bullet 6 and the Security subsection; (b) the "no recent terraform apply" concern is resolved via `infra/terraform/terraform.tfstate.backup` (Apr 16 2025, 34 AWS resources prefixed `cs6650-a4-*`), confirming an actual past deployment. The remaining items are judgment calls you still need to make.

1. **Context for the performance numbers**: the throughput / latency / stale-read numbers in bullet 2 come from the A4 coursework report (`~/Documents/Projects/CS6650/cs6650-assignments/assignment4/report.md`) — they were **actually measured by the team on AWS**, but they describe **the KV store's quorum behavior**, not the e-commerce stack as a whole. Phrase the bullet as "benchmarked a 5-node quorum-replicated KV store" — never as "my e-commerce microservices handle X req/s". Those are two different systems.
2. **Fargate vs. current EC2 stack — presentation strategy (not yet done)**: the A3 original Terraform (which I wrote) is **ECS Fargate + RabbitMQ NLB + multi-rule ALB** (see `~/Documents/Projects/CS6650/cs6650-assignments/assigement3/infrastructure/terraform/`); the **current repo's** `infra/terraform/` is A4's **EC2 + ALB single stack** (tfstate.backup confirms deployment, 2025 Apr, 5 × t3.micro). **The Fargate / ATW / NLB language in bullet 1 refers to the A3 version.** If the resume keeps that wording, either keep / link the original A3 IaC on GitHub or restore the Fargate version under a subfolder in the current repo's `infra/terraform/`.
3. **README documentation cleanup (not an integration item)**:
   - The README badge advertises "Replication Quorum (W+R>N)". The setup *is* configurable; A4 experiments covered W5R1 / W3R3 / W1R5, all of which satisfy W+R>N=5. Note that **W=5/R=1 on N=5 is effectively ROWA (read-one-write-all)**, not the canonical Dynamo-style quorum. If asked, answer "configurable quorum; benchmarks cover three representative points".
   - The README lists the KV node on Compose port `:8085`, but `docker-compose.kv.yml` maps host ports `8080–8084` across 5 nodes. Safer to say "5 KV nodes on ports 8080–8084".
4. **Individual vs. team attribution (now explicit, but still write carefully)**:
   - **A3 (e-commerce microservices)** — the 4 services' core code was written by teammates (Yunhong: shopping-cart + RabbitMQ; Qingyu: warehouse-consumer; Runxin: credit-card + bad-product). **My part = Module 4 (Terraform + Compose + deployment + ALB routing + ATW + report) + post-course refactor / merge + this round's Spring Security wiring.** Bullets 1 / 2 / 5 / 6 are phrased this way.
   - **A4 (KV)** — the core algorithmic code was written by teammates (Qingyu: leader-follower; Runxin: leaderless; Yunhong: load tester). **My part = infrastructure / deployment / integration hardening (version guard / 503 / follower-write rejection / routing) / experiment matrix / report.**
   - Replace any "I built" with "I led infrastructure / deployment / integration for a team-built …" — otherwise GitHub commits and the team reports will contradict the resume on inspection.
5. **`docs/product.md` and `docs/REFACTOR_CHECKLIST.md`**: I did not read these in full. If they track concrete refactors (LOC moved, modules consolidated) or product narrative (why, target users), lift the 1–2 highest-impact items into bullets 3 / 4 — but verify each is factual before reusing.
6. **`Module3/javaCon.md`** is your Java concurrency notes file (32 KB), unrelated to this repo's code; don't put it in a project bullet, but it's fair background to draw on during interview talk about `ConcurrentHashMap` / `AtomicInteger` / `synchronized` / `basicQos(1)`.
