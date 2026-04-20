# E-Commerce Microservices

> Consolidated course project for a distributed e-commerce system, with reusable API client tooling (A2) and distributed KV infrastructure (A4).

[![Java](https://img.shields.io/badge/Java-17-007396?logo=openjdk)](https://openjdk.org/projects/jdk/17/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.x-6DB33F?logo=springboot)](https://spring.io/projects/spring-boot)
[![RabbitMQ](https://img.shields.io/badge/RabbitMQ-3.13-FF6600?logo=rabbitmq)](https://www.rabbitmq.com/)
[![License](https://img.shields.io/badge/License-MIT-green)](LICENSE)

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
| `shopping-cart-service/` | Cart APIs, checkout orchestration, RabbitMQ producer |
| `credit-card-authorizer/` | Payment authorization API |
| `bad-product-service/` | Product API with configurable failure rate |
| `warehouse-consumer/` | Multi-thread RabbitMQ consumer with manual ack |
| `generated-client/` | A2 OpenAPI generated Java SDK (`org.openapitools:openapi-java-client`) |
| `client-part1/`, `client-part2/`, `single-thread-test/` | A2 load/perf client implementations |
| `kv-node/`, `load-tester/` | A4 distributed KV service and workload generator |
| `docker-compose.yml` | Main local integration stack |
| `infrastructure/`, `terraform/`, `scripts/`, `tests/` | Infra and test assets |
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
mvn -f generated-client/pom.xml -DskipTests install
mvn -f shopping-cart-service/pom.xml -DskipTests package
mvn -f kv-node/pom.xml -DskipTests package
```

### Run full local stack

```bash
docker compose up --build
```

---

## Testing

```bash
mvn -f shopping-cart-service/pom.xml test
mvn -f credit-card-authorizer/pom.xml test
mvn -f warehouse-consumer/pom.xml test
```

Note: Some historical modules may have environment/JDK-specific test behavior; prefer module-level runs.

---

## Documentation

- Active docs: `docs/`
- Historical markdowns moved from root: `docs/archive/`

---

## License

This project is licensed under the MIT License. See [LICENSE](LICENSE).
