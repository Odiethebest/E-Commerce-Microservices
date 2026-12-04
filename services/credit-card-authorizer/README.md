# Credit Card Authorizer Service

## Endpoints

- `POST /credit-card-authorizer/authorize`
- `GET /health`

Request body:

```json
{
  "credit_card_number": "1234-5678-9012-3456"
}
```

Responses:

- `200` with `{"status":"Authorized"}`
- `402` with unified error payload (`code/message/details/traceId/timestamp`)
- `400` for invalid format with unified error payload

## Local Run

From repository root:

```bash
mvn -q -pl services/credit-card-authorizer -am spring-boot:run
```

## Configuration

```properties
server.port=8082
app.credit-card.approval-rate=0.9
# Idempotency-Key decisions: how long and how many are kept, and the file that keeps them
# across restarts (empty: in memory only)
app.credit-card.idempotency.ttl=PT24H
app.credit-card.idempotency.max-entries=20000
app.credit-card.idempotency.journal=
```

Environment overrides:

```bash
CREDIT_CARD_APPROVAL_RATE=0.9
CREDIT_CARD_IDEMPOTENCY_TTL=PT24H
CREDIT_CARD_IDEMPOTENCY_MAX_ENTRIES=20000
CREDIT_CARD_IDEMPOTENCY_JOURNAL=/var/lib/credit-card-authorizer/idempotency.journal
```

deploy/docker-compose.yml sets the journal on the `credit-card-authorizer-data` volume. How the journal behaves, and why its volume is card data: docs/runbooks/failure-modes.md, "Payment idempotency".

## Test

```bash
mvn -q -pl services/credit-card-authorizer -am test
```
