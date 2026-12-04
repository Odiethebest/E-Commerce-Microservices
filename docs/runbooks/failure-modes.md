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
| checkout -> RabbitMQ | broker nack, message returned as unroutable, no confirm within 5 s, or publish failure | `503` | `ORDER_PUBLISH_FAILED` | Retry is not unbounded; the cart stays open for a retry |
| checkout | unexpected internal failure | `500` | `ORDER_PROCESSING_FAILED` | Last-resort mapping |
| any | malformed JSON, missing body, or non-numeric cart ID | `400` | `VALIDATION_ERROR` | Rejected by Spring MVC before the service runs |
| any | unknown route | `404` | `NOT_FOUND` | |
| any | unsupported HTTP method | `405` | `METHOD_NOT_ALLOWED` | `Allow` header lists the supported methods |
| any | unsupported `Content-Type` | `415` | `UNSUPPORTED_MEDIA_TYPE` | |
| any | other unexpected failure | `500` | `INTERNAL_ERROR` | Logged with its stack trace; the body never carries internal details |

## Idempotency Contract

- Checkout is idempotent per cart.
- Repeated successful checkout requests for the same cart return the same `orderId`.
- Order publish is executed exactly once per successfully checked-out cart.
- With KV enabled this also holds across restarts: a successful checkout saves the order ID in the cart's snapshot, so a cart loaded from KV after a restart returns that order ID on checkout and rejects `addItem` with `409`. The save is best effort: if KV is unreachable at that moment, a restart before the next successful save loses the checkout state.

## Concurrency Contract

- Checkouts of one cart run one at a time, so a cart is authorized and its order published at most once, including when several clients retry after a failed attempt.
- A cart's contents are frozen from the moment its checkout starts. An `addItem` that arrives meanwhile waits; it then fails with `409 INVALID_STATE` if the checkout succeeded, or applies if the checkout failed. An accepted item is therefore always in the published order.
- Two requests that load the same cart from the KV snapshot at once share one in-memory cart, so neither request's change is lost. The first to take the cart's lock makes the cart from its snapshot; the other uses that cart and drops its own read, so a checkout that ran in between is not undone by the older snapshot.

## Order Queue

- shopping-cart-service declares `warehouse_queue` (durable, not exclusive, not auto-deleted, no arguments) when it first connects to RabbitMQ, exactly as warehouse-consumer does. An order published before the consumer first starts is queued, not dropped.
- Publishing is mandatory: if the broker still cannot route an order, it returns it, and checkout fails with `503 ORDER_PUBLISH_FAILED` instead of reporting an order that was never queued.

## Cart and Order IDs

Without KV, carts live only in memory, and cart and order IDs start again at 1 when the service restarts.

With KV enabled, carts outlive a restart, so IDs must too:

- IDs come from blocks reserved in KV before use: `id-high-water:cart` and `id-high-water:order` hold the highest ID any run has reserved. A restarted service starts above it, so a new cart never gets the ID, and so the snapshot, of a cart already in KV. Up to one block of IDs is skipped at each restart.
- If KV has no `id-high-water:cart` yet but holds carts saved by an earlier release, which numbered carts from 1 at every start, the first block starts above the highest `cart:<id>` found. This assumes those IDs have no gaps.
- If no ID can be reserved because KV is unreachable, cart creation still succeeds: the cart gets a random ID of 2^30 or more, a range reserved IDs never reach, and is kept in memory only. It is never saved to KV, so it cannot overwrite or be mistaken for a saved cart, and it is lost on restart. The service logs `cart <id> is kept in memory only`. An order ID that cannot be reserved is drawn from the same range.
- After a failed reservation the service waits `app.kv.id-reservation-retry-delay-ms` (default `5000`) before calling KV for IDs again; carts created meanwhile are memory-only.
- `app.kv.id-block-size` (default `100`) sets how many IDs one KV write reserves.
- kv-node has no compare-and-set, so two instances reserving at the same moment could get the same block. This assumes a single shopping-cart-service instance, which is how it is deployed.

## External Call Resilience Boundaries

### Credit-card-authorizer

- Connect timeout: `app.cca.connect-timeout-ms` (default `1000`)
- Read timeout: `app.cca.read-timeout-ms` (default `2000`)
- Retry max attempts: `app.cca.retry.max-attempts` (default `3`)
- Retry backoff: `app.cca.retry.initial-backoff-ms` .. `app.cca.retry.max-backoff-ms` (defaults `100..500`)

Retries are applied only to transient failures (network/5xx/transport-level errors).

#### Payment idempotency

A retry must not charge twice when the first request reached the authorizer but its answer was lost, for example after a read timeout. Every payment request therefore carries an `Idempotency-Key` header (api/openapi.yaml, `processPayment`).

- shopping-cart-service gives each cart's payment attempt a random key. The client's retries send it unchanged.
- A later checkout of the same cart, with the same card, reuses the key while the attempt has no final answer: after `503 CCA_UNAVAILABLE`, or after `503 ORDER_PUBLISH_FAILED` following an approval. The authorizer then answers with its earlier decision instead of authorizing again.
- After a final answer (`402 DECLINED`, `400 INVALID_FORMAT`) or a successful checkout, the next checkout of the cart is a new payment with a new key. So is a checkout with another card.
- credit-card-authorizer keeps the decision for each key and answers a repeat of the key and card number with it, marked `Idempotent-Replayed: true`. It does not authorize again. Requests with the same key that arrive together are decided once. A key reused with another card number gets `422 IDEMPOTENCY_KEY_REUSED`; an empty key, or one longer than 255 characters, gets `400 INVALID_FORMAT`. A request without the header is authorized every time, as before.
- The authorizer keeps a key for `app.credit-card.idempotency.ttl` (default `PT24H`), at most `app.credit-card.idempotency.max-entries` keys (default `20000`, oldest dropped first).

Across restarts:

- shopping-cart-service, with KV enabled, saves the open attempt's key in the cart's snapshot before the authorizer hears of it, and removes it after a final answer. A checkout after a restart reuses the key, so it gets the authorizer's earlier decision too.
- The snapshot does not keep the card: card numbers are few enough that a hash of one is easy to reverse by guessing, and KV is shared. So after a restart the service sends the key with whatever card the checkout brings. If the authorizer answers `422 IDEMPOTENCY_KEY_REUSED`, the card is another one, and the service starts a new payment with a new key, as it would for a change of card before the restart. Until the authorizer has answered, the restored key stays open for any card.
- credit-card-authorizer, with `app.credit-card.idempotency.journal` set (env `CREDIT_CARD_IDEMPOTENCY_JOURNAL`), appends each decision to that file and forces it to disk before answering, and loads the file at startup. deploy/docker-compose.yml keeps the file on the `credit-card-authorizer-data` volume, so a recreated container keeps it too; `docker compose down -v` deletes it.
- If the authorizer cannot write a decision, it answers `500 INTERNAL_ERROR` and forgets the decision. No client saw that decision, so the retry, which shopping-cart-service sends with the same key, is decided afresh. A journal that cannot be opened at startup stops the authorizer from starting.
- A record cut short by a crash is skipped at startup, with a warning; the records after it still load. The file is rewritten with only live records at startup, and whenever it holds `max-entries` records that are no longer live.
- The journal holds a SHA-256 of each card number, which, like any unkeyed hash of a card number, is easy to reverse by guessing. Treat its volume as card data.

Limits: saving the key is best effort, like every snapshot; if KV is unreachable when a payment starts, a restart before the next successful save loses the key, and the next attempt is a new authorization. Without KV, or without a journal, that side keeps keys in memory only, as before. A key is dropped when the cart's payment changes card, so a checkout that goes back to the first card after another is a new authorization. The payment request carries no amount, so a replayed approval also covers items added to the cart after it; if the request ever carries an amount, the amount must be part of what a key is checked against.

### KV snapshot store (optional)

- Connect timeout: `app.kv.connect-timeout-ms` (default `500`)
- Read timeout: `app.kv.read-timeout-ms` (default `1000`)
- Retry max attempts: `app.kv.retry.max-attempts` (default `2`)
- Retry backoff: `app.kv.retry.initial-backoff-ms` .. `app.kv.retry.max-backoff-ms` (defaults `50..250`)

KV persistence/read failures do not fail cart API requests; behavior degrades to in-memory cart state. A cart created while KV is unreachable stays memory-only for good (see Cart and Order IDs).
