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
- [Architecture](#architecture)
- [Repository Layout](#repository-layout)
- [Services](#services)
- [Getting Started](#getting-started)
- [Testing](#testing)
- [Documentation](#documentation)
- [License](#license)

---

## Overview

This repository combines multiple assignment stages into one engineering workspace:

- **Business flow (A3 core)**: product service, shopping cart, credit-card authorization, RabbitMQ order pipeline, warehouse consumer.
- **Client/tooling reuse (A2)**: generated OpenAPI Java client and load-test client patterns.
- **Distributed storage reuse (A4)**: replicated key-value node and load tester, now usable as optional cart snapshot storage.

The current integration direction is:

1. Use A2 generated client as the shared API SDK.
2. Keep A3 services as the primary e-commerce workflow.
3. Reuse A4 KV service where distributed state is needed.

---

## Architecture

```
Client
  │
  ├── HTTP API
  ▼
Shopping Cart Service ───────▶ Credit Card Authorizer
  │
  ├── publish order (JSON)
  ▼
RabbitMQ ───────────────▶ Warehouse Consumer
  │
  └── optional cart snapshot persistence
      ▼
      KV Node (A4)

Product Service (good/bad instances) is deployed independently and routed by compose/ALB setup.
```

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

## Services

Core local ports (default):

- `8080`: Product Service
- `8081`: Shopping Cart Service
- `8082`: Credit Card Authorizer
- `8085`: KV Node (optional integration path)
- `5672` / `15672`: RabbitMQ AMQP / Management UI

---

## Getting Started

### Prerequisites

- Java 17+
- Maven 3.8+
- Docker + Docker Compose

### Build shared SDK and services

```bash
mvn -f clients/generated-client/pom.xml -DskipTests install
mvn -f services/shopping-cart-service/pom.xml -DskipTests package
mvn -f services/kv-node/pom.xml -DskipTests package
```

### Run full local stack

```bash
docker compose -f deploy/docker-compose.yml up --build
```

KV-only cluster variants:

```bash
docker compose -f deploy/docker-compose.leader-follower.yml up --build
docker compose -f deploy/docker-compose.leaderless.yml up --build
```

---

## Testing

```bash
mvn -f services/shopping-cart-service/pom.xml test
mvn -f services/credit-card-authorizer/pom.xml test
mvn -f services/warehouse-consumer/pom.xml test
```

Note: Some historical modules may have environment/JDK-specific test behavior; prefer module-level runs.

---

## Documentation

- Active docs: `docs/`
- Historical markdowns moved from root: `docs/archive/`

---

## License

This project is licensed under the MIT License. See [LICENSE](LICENSE).
