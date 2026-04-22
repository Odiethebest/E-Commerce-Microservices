# Local Development Runbook

## Prerequisites

- Java 17+
- Maven 3.8+
- Docker + Docker Compose

## Canonical Build Path

```bash
mvn -q -DskipTests package
mvn -q test
```

## Static Lint Checks

```bash
scripts/lint-java.sh
scripts/lint-shell.sh
scripts/lint-terraform.sh
```

## API Contract Workflow

```bash
api/scripts/openapi-lint.sh
api/scripts/check-openapi-backward-compat.sh
api/scripts/generate-sdk.sh
```

## Compose Workflows

Core services:

```bash
docker compose -f deploy/docker-compose.yml --env-file deploy/.env.example up --build
```

KV leader-follower:

```bash
docker compose -f deploy/docker-compose.kv.yml -f deploy/docker-compose.leader-follower.yml --env-file deploy/.env.example up --build
```

KV leaderless:

```bash
docker compose -f deploy/docker-compose.kv.yml -f deploy/docker-compose.leaderless.yml --env-file deploy/.env.example up --build
```

## Minimal Integration Suite

```bash
tests/integration/run-compose-integration.sh
```

## Compose Mode Smoke Tests

```bash
tests/smoke/run-compose-modes.sh
```
