# Frontend API Reserve Plan (Archived)

> Historical planning document. Non-authoritative after refactor freeze.

## 1. Objective

Define backend API reservations required for a future web frontend, based on current microservices.

Design principle:
- Frontend should call only one unified API entrypoint (`API Gateway/BFF`).
- Frontend must not directly call internal microservices.

## 2. API Boundary

Public boundary:
- `/api/v1/*` exposed to frontend.

Internal-only boundary:
- payment authorizer internals
- warehouse consumer internals
- KV node internals (`/internal`, replication endpoints)
- message queue/broker interfaces

## 3. P0 APIs (Required for usable frontend)

### Auth & Session

- `POST /api/v1/auth/login`
- `POST /api/v1/auth/refresh`
- `POST /api/v1/auth/logout`
- `GET /api/v1/users/me`

### Product Browsing

- `GET /api/v1/products`
  - query: `page`, `pageSize`, `category`, `keyword`, `sort`
- `GET /api/v1/products/{id}`

### Cart

- `GET /api/v1/cart`
- `POST /api/v1/cart/items`
- `PATCH /api/v1/cart/items/{itemId}`
- `DELETE /api/v1/cart/items/{itemId}`
- `DELETE /api/v1/cart`

### Checkout & Orders

- `POST /api/v1/checkout/preview`
  - return: pricing summary, inventory check result, validation warnings
- `POST /api/v1/checkout/submit`
  - must support `Idempotency-Key` header
- `GET /api/v1/orders`
- `GET /api/v1/orders/{orderId}`

## 4. P1 APIs (Strongly recommended)

### Order Tracking

- `GET /api/v1/orders/{orderId}/timeline`
  - states: created, paid, reserved, shipped, failed

### Inventory Availability

- `GET /api/v1/products/{id}/availability`

### User Address Book

- `GET /api/v1/users/me/addresses`
- `POST /api/v1/users/me/addresses`
- `PATCH /api/v1/users/me/addresses/{addressId}`
- `DELETE /api/v1/users/me/addresses/{addressId}`

### Payment Tokenization (preferred over raw card submission)

- `POST /api/v1/payments/intents`
- `POST /api/v1/payments/confirm`

## 5. Unified API Conventions

### Versioning

- Use `/api/v1` as the initial stable namespace.

### Error Response

Standard error body:

```json
{
  "code": "VALIDATION_ERROR",
  "message": "quantity must be >= 1",
  "details": [],
  "traceId": "req-abc123"
}
```

### Pagination

Use:
- request: `page`, `pageSize`
- response: `items`, `page`, `pageSize`, `total`

### Observability

- support/propagate `X-Request-Id`
- include `traceId` in error payload

### Security

- consistent auth scheme (JWT recommended)
- explicit CORS policy for frontend origin(s)
- rate limits on auth/checkout endpoints

## 6. Mapping to Current Repository

Current services can back these APIs via BFF composition:
- product-related routes -> product service
- cart/checkout routes -> shopping-cart service
- payment decision -> credit-card-authorizer (internal)
- order fulfillment state -> warehouse flow + persistence
- optional cart snapshot -> KV integration (internal, not exposed)

## 7. Minimum Next Step

Before frontend implementation, publish `OpenAPI v1` for all P0 routes under `/api/v1/*` and treat it as contract source of truth.
