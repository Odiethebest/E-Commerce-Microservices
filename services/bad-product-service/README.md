# Product Service (`bad-product-service`)

This module uses one runtime-configurable codebase for both normal and degraded product behavior.

## Endpoints

- `POST /product`
- `GET /products/{productId}`
- `GET /health`

`POST /product` failure behavior is controlled by runtime error injection rate.

## Naming Strategy Decision

- Chosen strategy: runtime profile via `PRODUCT_SERVICE_ERROR_RATE`.
- `0.0` means stable behavior.
- `0.5` simulates degraded behavior for traffic-shifting experiments.

## Error and Health Conventions

- Error payload uses `code/message/details/traceId/timestamp`.
- Health payload uses `status/service/timestamp` and returns `200` while process is up.

## Local Run

From repository root:

```bash
mvn -q -pl services/bad-product-service -am spring-boot:run
```

## Configuration

```properties
server.port=8080
app.product.error-rate=0.5
```

Environment override:

```bash
PRODUCT_SERVICE_ERROR_RATE=0.5
```

## Test

```bash
mvn -q -pl services/bad-product-service -am test
```
