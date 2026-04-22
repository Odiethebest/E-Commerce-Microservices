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
```

Environment override:

```bash
CREDIT_CARD_APPROVAL_RATE=0.9
```

## Test

```bash
mvn -q -pl services/credit-card-authorizer -am test
```
