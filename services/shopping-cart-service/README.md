# Shopping Cart Service

## Endpoints

- `POST /shopping-cart`
- `POST /shopping-carts/{cartId}/addItem`
- `GET /shopping-carts/{cartId}`
- `POST /shopping-carts/{cartId}/checkout`
- `GET /health`

## Layering

- Controller handles transport only.
- Business logic/state transitions are implemented in `ShoppingCartService`.
- External integrations are isolated behind interfaces:
  - `PaymentAuthorizer`
  - `OrderPublisher`
  - `CartSnapshotStore`

## Checkout Idempotency

- Repeated `POST /shopping-carts/{cartId}/checkout` on the same already-successful cart returns the same `orderId`.
- Order publish is executed once per cart checkout.
- Adding new items after checkout returns `409 INVALID_STATE`.
- A checkout retried while its payment has no final answer sends the same `Idempotency-Key`, so the card is not charged twice; with KV enabled the key is in the cart's snapshot and outlives a restart (docs/runbooks/failure-modes.md, "Payment idempotency").

## Configuration

```properties
app.rabbitmq.queue=warehouse_queue
app.cca.base-url=http://localhost:8082
app.cca.connect-timeout-ms=1000
app.cca.read-timeout-ms=2000
app.cca.retry.max-attempts=3
app.cca.retry.initial-backoff-ms=100
app.cca.retry.max-backoff-ms=500
app.kv.enabled=false
app.kv.base-url=http://localhost:8080
app.kv.connect-timeout-ms=500
app.kv.read-timeout-ms=1000
app.kv.retry.max-attempts=2
app.kv.retry.initial-backoff-ms=50
app.kv.retry.max-backoff-ms=250
```

Environment overrides:

- `APP_RABBITMQ_QUEUE`
- `APP_CCA_BASE_URL`
- `APP_CCA_CONNECT_TIMEOUT_MS`
- `APP_CCA_READ_TIMEOUT_MS`
- `APP_CCA_RETRY_MAX_ATTEMPTS`
- `APP_CCA_RETRY_INITIAL_BACKOFF_MS`
- `APP_CCA_RETRY_MAX_BACKOFF_MS`
- `APP_KV_ENABLED`
- `APP_KV_BASE_URL`
- `APP_KV_CONNECT_TIMEOUT_MS`
- `APP_KV_READ_TIMEOUT_MS`
- `APP_KV_RETRY_MAX_ATTEMPTS`
- `APP_KV_RETRY_INITIAL_BACKOFF_MS`
- `APP_KV_RETRY_MAX_BACKOFF_MS`

## Local Run

From repository root:

```bash
mvn -q -pl services/shopping-cart-service -am spring-boot:run
```

## Test

```bash
mvn -q -pl services/shopping-cart-service -am test
```
