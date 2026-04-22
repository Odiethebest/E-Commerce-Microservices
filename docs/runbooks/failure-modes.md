# Failure Modes Runbook

This runbook documents deterministic failure behavior for the core checkout path.

## Core Checkout Flow

1. `POST /shopping-cart`
2. `POST /shopping-carts/{cartId}/addItem`
3. `POST /shopping-carts/{cartId}/checkout`

The checkout path calls two external systems:

- credit-card-authorizer (HTTP)
- RabbitMQ (order publish)

KV snapshot persistence is optional and non-blocking.

## Deterministic Error Mapping

| Step | Failure condition | HTTP status | Error code | Notes |
|---|---|---|---|---|
| create cart | `customer_id < 1` or null | `400` | `VALIDATION_ERROR` | Request rejected immediately |
| add item | unknown cart | `404` | `NOT_FOUND` | No mutation |
| add item | invalid product/quantity | `400` | `VALIDATION_ERROR` | No mutation |
| add item | cart already checked out | `409` | `INVALID_STATE` | Post-checkout mutation blocked |
| checkout | unknown cart | `404` | `NOT_FOUND` | No external side effects |
| checkout | missing card number | `400` | `VALIDATION_ERROR` | No external side effects |
| checkout | empty cart | `400` | `INVALID_STATE` | No external side effects |
| checkout -> CCA | invalid card format | `400` | `INVALID_FORMAT` | From CCA 400 |
| checkout -> CCA | payment declined | `402` | `DECLINED` | From CCA 402 |
| checkout -> CCA | timeout/5xx/transient failure after retry exhaustion | `503` | `CCA_UNAVAILABLE` | Retry is bounded |
| checkout -> RabbitMQ | broker nack / publish failure | `503` | `ORDER_PUBLISH_FAILED` | Retry is not unbounded |
| checkout | unexpected internal failure | `500` | `ORDER_PROCESSING_FAILED` | Last-resort mapping |

## Idempotency Contract

- Checkout is idempotent per cart.
- Repeated successful checkout requests for the same cart return the same `orderId`.
- Order publish is executed exactly once per successfully checked-out cart.

## External Call Resilience Boundaries

### Credit-card-authorizer

- Connect timeout: `app.cca.connect-timeout-ms` (default `1000`)
- Read timeout: `app.cca.read-timeout-ms` (default `2000`)
- Retry max attempts: `app.cca.retry.max-attempts` (default `3`)
- Retry backoff: `app.cca.retry.initial-backoff-ms` .. `app.cca.retry.max-backoff-ms` (defaults `100..500`)

Retries are applied only to transient failures (network/5xx/transport-level errors).

### KV snapshot store (optional)

- Connect timeout: `app.kv.connect-timeout-ms` (default `500`)
- Read timeout: `app.kv.read-timeout-ms` (default `1000`)
- Retry max attempts: `app.kv.retry.max-attempts` (default `2`)
- Retry backoff: `app.kv.retry.initial-backoff-ms` .. `app.kv.retry.max-backoff-ms` (defaults `50..250`)

KV persistence/read failures do not fail cart API requests; behavior degrades to in-memory cart state.
