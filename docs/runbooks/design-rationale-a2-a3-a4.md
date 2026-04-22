# A2/A3/A4 Reuse Rationale

## Scope Decision

- A3 business flow is the core runtime path.
- A2 contributes contract-first API and generated SDK reuse.
- A4 KV stack is optional and integrated behind feature/config switches.

## Key Design Choices

1. API contract source is single-path (`api/openapi.yaml`) to avoid divergence.
2. Shopping cart reuses A2 generated client for credit-card authorization calls.
3. Product service keeps one codebase and uses runtime error injection (`PRODUCT_SERVICE_ERROR_RATE`) instead of separate good/bad code forks.
4. KV snapshot persistence is optional (`APP_KV_ENABLED`) so A3 flow works without A4 dependency.

## Maintainability Outcome

- One root build/test path for maintained modules.
- One compose path per runtime mode (core, KV leader-follower, KV leaderless).
- Historical assignment artifacts removed from active documentation paths to reduce ambiguity.

## Frontend Boundary Reserve

If a web frontend is introduced later, keep one public API boundary and do not expose internal service endpoints directly.

- Public boundary should be versioned (`/api/v1/*`) behind a gateway/BFF layer.
- Internal-only surfaces remain private (payment internals, warehouse consumer, KV node replication APIs, broker interfaces).
- Checkout submission should preserve idempotent semantics via `Idempotency-Key`.
- Error schema and `X-Request-Id` propagation should stay aligned with current service conventions.
