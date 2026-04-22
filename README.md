# E-Commerce Microservices

> Consolidated course project for a distributed e-commerce system, with reusable API client tooling (A2) and distributed KV infrastructure (A4).

[![AWS](https://img.shields.io/badge/AWS-Cloud-232F3E?logo=amazonaws)](https://aws.amazon.com/)
[![Terraform](https://img.shields.io/badge/Terraform-IaC-7B42BC?logo=terraform)](https://www.terraform.io/)
[![Quorum Replication](https://img.shields.io/badge/Replication-Quorum%20(W%2BR%3EN)-3B82F6)](services/kv-node/)
[![OpenAPI](https://img.shields.io/badge/OpenAPI-Contract%20First-6BA539?logo=swagger)](api/openapi.yaml)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.x-6DB33F?logo=springboot)](https://spring.io/projects/spring-boot)
[![RabbitMQ](https://img.shields.io/badge/RabbitMQ-3.13-FF6600?logo=rabbitmq)](https://www.rabbitmq.com/)

---

## Table of Contents

- [Overview](#overview)
- [Canonical Architecture Statement](#canonical-architecture-statement)
- [Architecture](#architecture)
- [Build Entrypoint Policy](#build-entrypoint-policy)
- [CI Minimum Gates](#ci-minimum-gates)
- [Repository Layout](#repository-layout)
- [Root Tree Review (P3)](#root-tree-review-p3)
- [Services](#services)
- [Quickstart (Final)](#quickstart-final)
- [Testing](#testing)
- [Infrastructure](#infrastructure)
- [Documentation](#documentation)
- [License](#license)

---

## Overview

This repository combines multiple assignment stages into one engineering workspace:

- **Business flow (A3 core)**: product service, shopping cart, credit-card authorization, RabbitMQ order pipeline, warehouse consumer.
- **Client/tooling reuse (A2)**: generated OpenAPI Java client and load-test client patterns.
- **Distributed storage reuse (A4)**: replicated key-value node and load tester, now usable as optional cart snapshot storage.

## Canonical Architecture Statement

The repository has one canonical architecture boundary:

- **Core (maintained, production-path for this repo)**:
  - `api/openapi.yaml` contract + `clients/generated-client` SDK
  - `services/shopping-cart-service`
  - `services/credit-card-authorizer`
  - `services/bad-product-service` (used as both good/bad runtime profile via `PRODUCT_SERVICE_ERROR_RATE`)
  - `services/warehouse-consumer`
  - `deploy/docker-compose.yml` local integrated runtime
- **Optional (maintained, non-core integration path)**:
  - `services/kv-node`
  - `clients/load-tester`
  - KV snapshot integration from shopping cart via `KV_ENABLED`
- **Archived (non-authoritative)**:
  - Historical Terraform/ECS stack moved to `infra/archive/terraform-ecs-a3`

---

## Architecture

```mermaid
flowchart LR
  C[Client] --> SC[Shopping Cart Service]
  SC --> CCA[Credit Card Authorizer]
  SC -->|publish order JSON| MQ[RabbitMQ]
  MQ --> WC[Warehouse Consumer]
  SC -->|optional cart snapshot| KV[KV Node (A4)]
  PS[Product Service] -. independent runtime .-> C
```

Product service runs independently (error rate controlled by `PRODUCT_SERVICE_ERROR_RATE`).

---

## Build Entrypoint Policy

This repo has one standard build entrypoint:

- **Root build is authoritative for maintained modules**:
  - `mvn -q -DskipTests package`
- **Root test is authoritative for maintained module unit tests**:
  - `mvn -q test`
- **Module build is allowed only for focused local iteration**:
  - Example: `mvn -q -pl services/shopping-cart-service -am test`

Maintained modules are declared in root [pom.xml](pom.xml).

---

## CI Minimum Gates

CI is required to run these gates on every change:

1. Maven build (`mvn -q -DskipTests package`)
2. Unit tests (`mvn -q test`)
3. Static lint checks
   - Java lint (`scripts/lint-java.sh`)
   - Shell lint (`scripts/lint-shell.sh`)
   - Terraform fmt check (`scripts/lint-terraform.sh`)
4. Docker Compose config validation
   - `docker compose -f deploy/docker-compose.yml config`
   - `docker compose -f deploy/docker-compose.kv.yml -f deploy/docker-compose.leader-follower.yml config`
   - `docker compose -f deploy/docker-compose.kv.yml -f deploy/docker-compose.leaderless.yml config`
5. Compose mode smoke tests (KV)
   - `tests/smoke/run-compose-modes.sh`
6. Compose smoke integration test
   - `tests/integration/run-compose-integration.sh`
7. Terraform validation (single active stack)
   - `terraform -chdir=infra/terraform init -backend=false`
   - `terraform -chdir=infra/terraform validate`

Workflow file: `.github/workflows/ci.yml`.

---

## Repository Layout

| Path | Purpose |
|---|---|
| `services/` | Runtime services: shopping cart, credit card, product, warehouse, KV node |
| `clients/` | OpenAPI SDK and load/performance clients |
| `deploy/` | Docker Compose entrypoints for local environments |
| `infra/` | Terraform and ops scripts/assets |
| `api/` | OpenAPI contract and IDL helper scripts |
| `docs/` | Active docs + archived historical markdowns |

---

## Root Tree Review (P3)

Root is intentionally limited to repository-level control files and top-level modules:

- Build/governance: `pom.xml`, `.github/workflows/`, `REFACTOR_CHECKLIST.md`
- Project docs: `README.md`, `LICENSE`
- Maintained module roots: `api/`, `services/`, `clients/`, `deploy/`, `infra/`, `docs/`, `tests/`, `scripts/`
- Archived planning docs are under `docs/archive/` (for example `docs/archive/FRONTEND_API_RESERVE.md`)

---

## Services

Core local ports (default):

- `8080`: Product Service
- `8081`: Shopping Cart Service
- `8082`: Credit Card Authorizer
- `8085`: KV Node (optional integration path)
- `5672` / `15672`: RabbitMQ AMQP / Management UI

---

## Quickstart (Final)

### Prerequisites

- Java 17+
- Maven 3.8+
- Docker + Docker Compose

### 1. Build maintained modules

```bash
mvn -q -DskipTests package
```

### 2. Run unit tests

```bash
mvn -q test
```

### 3. Start core runtime (A3 + A2 path)

```bash
docker compose -f deploy/docker-compose.yml --env-file deploy/.env.example up --build
```

### 4. Run compose smoke/integration checks

```bash
tests/smoke/run-compose-modes.sh
tests/integration/run-compose-integration.sh
```

### 5. Optional KV-only modes

```bash
docker compose -f deploy/docker-compose.kv.yml -f deploy/docker-compose.leader-follower.yml --env-file deploy/.env.example up --build
docker compose -f deploy/docker-compose.kv.yml -f deploy/docker-compose.leaderless.yml --env-file deploy/.env.example up --build
```

---

## Testing

```bash
mvn -q test
```

For focused work on one module:

```bash
mvn -q -pl services/shopping-cart-service -am test
```

---

## Infrastructure

- Active Terraform source-of-truth: `infra/terraform`
- Archived Terraform stack: `infra/archive/terraform-ecs-a3`
- Infra runbook: `infra/README.md`

---

## Documentation

- Operational docs: `docs/runbooks/`
- Failure-mode contract: `docs/runbooks/failure-modes.md`
- Deploy compose usage matrix: `deploy/README.md`
- API contract-first workflow: `api/README.md`
- Historical docs (non-authoritative): `docs/archive/`

---

## License

This project is licensed under the MIT License. See [LICENSE](LICENSE).
