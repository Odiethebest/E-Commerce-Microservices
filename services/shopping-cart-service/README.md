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

## Configuration

```properties
app.rabbitmq.queue=warehouse_queue
app.cca.base-url=http://localhost:8082
app.kv.enabled=false
app.kv.base-url=http://localhost:8080
```

Environment overrides:

- `APP_RABBITMQ_QUEUE`
- `APP_CCA_BASE_URL`
- `APP_KV_ENABLED`
- `APP_KV_BASE_URL`

## Local Run

From repository root:

```bash
mvn -q -pl services/shopping-cart-service -am spring-boot:run
```

## Test

```bash
mvn -q -pl services/shopping-cart-service -am test
```
