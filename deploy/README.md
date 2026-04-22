# Deploy Compose Runbook

This directory has one canonical compose entrypoint per runtime mode.

## Files

- `docker-compose.yml`: base compose for core e-commerce services.
- `docker-compose.kv.yml`: base compose for KV cluster nodes.
- `docker-compose.leader-follower.yml`: KV leader-follower overlay.
- `docker-compose.leaderless.yml`: KV leaderless overlay.
- `.env.example`: default environment values template.

## Usage Matrix

| Mode | Command |
|---|---|
| Core services | `docker compose -f deploy/docker-compose.yml --env-file deploy/.env.example up --build` |
| KV leader-follower | `docker compose -f deploy/docker-compose.kv.yml -f deploy/docker-compose.leader-follower.yml --env-file deploy/.env.example up --build` |
| KV leaderless | `docker compose -f deploy/docker-compose.kv.yml -f deploy/docker-compose.leaderless.yml --env-file deploy/.env.example up --build` |

Use `docker compose ... config` for dry-run validation of any mode.
