# Integration Test Suite

This directory contains compose-backed integration checks for the core e-commerce flow.

## Covered Scenarios

- `shopping-cart-service -> credit-card-authorizer` call path during checkout.
- `shopping-cart-service -> RabbitMQ -> warehouse-consumer` publish/consume path.
- KV snapshot fallback behavior when KV is enabled but unavailable.

## Run

From repository root:

```bash
tests/integration/run-compose-integration.sh
```

The script manages its own compose lifecycle and tears everything down on exit.
