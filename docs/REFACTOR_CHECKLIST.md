# E-Commerce Microservices Refactor Checklist

> Single-owner execution plan  
> Goal: consolidate A2 + A3 + A4 into one maintainable, production-style repository.

## 1. Scope and Final Target

- Keep the integration direction: `A3 core business` + `A2 OpenAPI SDK reuse` + `A4 KV as optional distributed state`.
- Make the repository predictable for one-person long-term maintenance.
- Eliminate duplicated sources, stale paths, and build/deploy ambiguity.

## 2. Execution Rules (Single Owner)

- Work in small, reversible PR-sized commits.
- Finish `P0` before touching business behavior.
- Every phase ends with explicit verification commands and a short changelog note.
- Prefer deleting duplicates over “temporarily keeping both”.

## 3. Priority Plan

## P0 - Foundation (must finish first)

### Root `/`

- [x] Define one canonical architecture statement in `README.md` (what is core vs optional).
- [x] Standardize build entrypoint policy (root build vs module build responsibilities).
- [x] Add/verify CI minimum gates:
  - [x] Maven build
  - [x] Unit tests
  - [x] Docker Compose config validation
  - [x] Terraform validation

**Done when**
- New clone can run a documented build path without guessing.
- CI covers all maintained modules.

### `infra/`

- [x] Resolve dual Terraform stacks:
  - [x] Choose one as active (`infra/terraform` or `infra/infrastructure/terraform`)
  - [x] Move the other to archive or remove it
- [x] Fix broken script paths after repo reorg (currently old jar paths are referenced).
- [x] Remove hardcoded environment data from scripts (IPs, ALB DNS, local absolute assumptions).
- [x] Add `infra/README.md` runbook for local + AWS workflow.

**Done when**
- Infra scripts run against current directory layout without manual patching.
- Terraform source-of-truth is unique and documented.

---

## P1 - Root-directory cleanup by folder

### `api/`

- [x] Keep a single OpenAPI contract source (`api/openapi.yaml` as default).
- [x] Remove contract duplicates (`api/idl/improved_api.yaml` if redundant).
- [x] Add contract quality gates:
  - [x] OpenAPI lint
  - [x] backward-compat check (at least basic diff gate)
- [x] Define SDK generation command in one script.

**Done when**
- API changes follow one contract-first path.
- SDK generation is reproducible by command.

### `services/`

- [x] Unify service-level conventions:
  - [x] error response schema
  - [x] health endpoint behavior
  - [x] config key naming style
  - [x] logging fields
- [x] Unify dependency baselines (Spring Boot / plugin versions).
- [x] Refactor shopping-cart:
  - [x] keep controller thin
  - [x] move business logic/state transitions into service layer
  - [x] isolate external calls (CCA, RabbitMQ, KV) behind clear interfaces
- [x] Add missing tests for credit-card-authorizer and product service.
- [x] Decide naming strategy for product service:
  - [x] either runtime error injection profile
  - [ ] or separate bad/good deployment variants with same codebase

**Done when**
- Service behavior is testable module-by-module.
- Cross-service contracts are explicit and consistent.

### `clients/`

- [x] Classify clients into:
  - [x] active tools
  - [x] legacy experiment artifacts
- [x] Remove legacy clients (`client-part1`, `client-part2`, `single-thread-test`) from `clients/` and keep historical context in archive docs.
- [x] Keep `generated-client` and `load-tester` as maintained modules.
- [x] Remove repository noise from experiment outputs (large CSV/PNG artifacts), keep only reproducibility scripts and minimal sample output.
- [x] Align default endpoints with current deployed routes.

**Done when**
- `clients/` is readable in under 30 seconds.
- Only maintained tooling remains in primary paths.

### `deploy/`

- [x] Normalize compose strategy:
  - [x] one base compose
  - [x] mode-specific overlays (leader-follower / leaderless)
- [x] Remove duplicate compose entrypoints from service subfolders if they are historical only.
- [x] Add `.env.example` and compose usage matrix.

**Done when**
- Local startup has one obvious command path per mode.
- Compose files do not duplicate large blocks unnecessarily.

### `docs/`

- [x] Split docs into:
  - [x] `docs/runbooks/` (current operational docs)
  - [x] historical assignment artifacts migrated or removed from active tree
- [x] Update outdated paths and old folder names in active docs.
- [x] Keep design rationale docs for A2/A3/A4 reuse decisions.

**Done when**
- Active docs match current filesystem and commands.
- Archive docs are clearly marked non-authoritative.

---

## P2 - Behavior hardening

### Cross-cutting reliability

- [x] Add resilience patterns where needed:
  - [x] external call timeout settings
  - [x] retry policy boundaries
  - [x] failure mapping consistency
- [x] Add idempotency strategy for checkout/order publish path.
- [x] Verify RabbitMQ publish/consume guarantees in tests.
- [x] Verify KV integration fallback behavior when KV is disabled/unavailable.

**Done when**
- Main business flow failure modes are deterministic and documented.

### Testing and quality

- [x] Add minimal integration test suite:
  - [x] shopping-cart -> CCA
  - [x] shopping-cart -> RabbitMQ -> warehouse-consumer
  - [x] optional KV snapshot path
- [x] Add smoke tests for compose modes.
- [x] Add static checks (format/lint) for Java, shell, and Terraform.

**Done when**
- Regression risk is controlled by automated checks, not memory.

---

## P3 - Finish and freeze

- [x] Repository tree review: confirm root is minimal and intentional.
- [x] Remove dead scripts, dead docs, and stale references.
- [x] Publish final `README` quickstart + architecture diagram aligned with code.
- [x] Tag a baseline release (e.g., `v1-refactor-baseline`).

**Done when**
- The repository is ready for feature development without further structural cleanup.

## 4. Suggested Execution Order (single-owner)

1. `P0 foundation`  
2. `P1 per-root cleanup` in this order: `infra -> api -> services -> deploy -> clients -> docs -> root polish`  
3. `P2 hardening`  
4. `P3 freeze`

## 5. Verification Checklist (run at end of each phase)

```bash
# Build
mvn -q -DskipTests package

# Module sanity
mvn -q -DskipTests package -f services/shopping-cart-service/pom.xml
mvn -q -DskipTests package -f services/credit-card-authorizer/pom.xml
mvn -q -DskipTests package -f services/bad-product-service/pom.xml
mvn -q -DskipTests package -f services/warehouse-consumer/pom.xml

# Compose config validation
docker compose -f deploy/docker-compose.yml config
docker compose -f deploy/docker-compose.kv.yml -f deploy/docker-compose.leader-follower.yml config
docker compose -f deploy/docker-compose.kv.yml -f deploy/docker-compose.leaderless.yml config

# Terraform validation (choose the single active stack path)
terraform -chdir=infra/terraform validate
```

## 6. Change Log Template (recommended for each refactor batch)

- Scope:
- Directories touched:
- Breaking change:
- Migration required:
- Validation commands:
- Result:
