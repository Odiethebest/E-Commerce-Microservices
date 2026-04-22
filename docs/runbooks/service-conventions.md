# Service Conventions

This repository standardizes cross-service behavior for maintained HTTP services.

## Error Response Schema

Use a shared structure across services:

```json
{
  "code": "VALIDATION_ERROR",
  "message": "Human-readable error",
  "details": null,
  "traceId": "request-trace-id",
  "timestamp": "2026-04-21T18:40:00Z"
}
```

## Health Endpoint Behavior

- Path: `GET /health`
- Response shape: `{ "status": "UP", "service": "<service-name>", "timestamp": "<iso-8601>" }`
- Must return `200` while process is up.

## Configuration Naming

- Application keys use `app.*` style.
- Environment variables use uppercase snake case and map into `app.*`.
- Legacy keys may be accepted as fallback only during transition.

## Logging Fields

- Include service identity and request trace ID in log pattern.
- HTTP services emit/propagate `X-Request-Id` and bind it to MDC `traceId`.

## Shopping Cart Layering

- Controller remains transport-only.
- Business logic and state transitions live in service layer.
- External calls are isolated behind interfaces:
  - `PaymentAuthorizer`
  - `OrderPublisher`
  - `CartSnapshotStore`
