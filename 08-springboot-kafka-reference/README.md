# 08 · Kafka Event-Driven Flow

Transactional outbox, idempotent consumers, retries with backoff, dead-letter topics with replay, and versioned events.

Part of the [Spring API reference collection](../README.md) — Java 21, Spring Boot 3.5, PostgreSQL + Flyway,
JWT security, Problem Details errors, OpenAPI, Micrometer/Prometheus, Testcontainers, Docker and Kubernetes.

## What it shows

- **Transactional outbox**: business rows and their events commit together; a relay publishes `outbox_events` to Kafka (`acks=all`, idempotent producer), safe on several instances (`FOR UPDATE SKIP LOCKED`)
- **Ordering**: the message key is the aggregate id (orders and their payments share it), so events for one order stay in one partition, in order; the relay stops a batch at the first failure
- **Idempotent consumers**: the side effect, a `processed_events` marker and an audit row commit in one transaction; redelivered events are logged as `DUPLICATE` and skipped
- **Retries**: transient failures are retried in place with exponential backoff; permanent ones (bad JSON, unknown version, invalid data) go straight to `<topic>.DLT`
- **Dead letters** are captured from every `*.DLT` topic into the database with the original topic and exception; replay one/all or discard
- **Schema evolution**: an envelope with `eventType` + `version`; `user.created` v1 (`name`) is upcast to v2 (`firstName`, `lastName`) before handlers see it
- Kafka UI (http://localhost:8080) and health details (brokers, outbox backlog, open dead letters)

## Quick start

```bash
docker compose -f docker/docker-compose.yml up --build      # app + postgres + kafka
```

| What | URL |
|---|---|
| API + Swagger | http://localhost:8088/swagger-ui.html |
| Kafka UI | http://localhost:8080 (project compose or root infra) |
| Topics | `user.created`, `order.created`, `payment.completed` (+ `.DLT` each), 3 partitions |

Get a token with `POST /api/v1/auth/token`, then send `Authorization: Bearer <token>`.

| User | Password | Roles |
|---|---|---|
| `admin` | `Admin@123!` | ADMIN, USER |
| `alice` | `Alice@123!` | USER |
| `bob` | `Bob@123!` | USER |

Passwords come from `ADMIN_PASSWORD`, `ALICE_PASSWORD`, `BOB_PASSWORD` (defaults above). They are for local use only.

## API

### Endpoints

| Method | Path | Who | What |
|---|---|---|---|
| POST | `/api/orders` | user | place an order → `order.created` |
| GET | `/api/orders/{id}` | user | watch `CREATED → CONFIRMED/REJECTED → PAID` as consumers work |
| POST | `/api/orders/{id}/payments` | user | `payment.completed` (amount must equal the total) |
| POST | `/api/events/users` | user | `user.created` v2 |
| POST | `/api/events/users/legacy` | user | `user.created` v1 (old schema, upcast by consumers) |
| GET | `/api/kafka/outbox`, `/api/kafka/outbox/stats` | ADMIN | relay state |
| POST | `/api/kafka/outbox/{id}/retry` | ADMIN | FAILED → PENDING |
| GET | `/api/kafka/event-log?topic=` | ADMIN | what consumers processed / skipped |
| GET | `/api/kafka/dlq`, `/dlq/stats`, `/dlq/{id}` | ADMIN | dead letters |
| POST | `/api/kafka/dlq/{id}/replay`, `/dlq/replay-all`, `/dlq/{id}/discard` | ADMIN | resolve dead letters |

Test hooks for consumer failures: `customerId` starting with `flaky-` (transient → retried → DLT) or `invalid-` (permanent → DLT immediately).

### Example

```bash
TOKEN=$(curl -s -X POST http://localhost:8088/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}' | jq -r .accessToken)
ADMIN=$(curl -s -X POST http://localhost:8088/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"Admin@123!"}' | jq -r .accessToken)
```

```bash
ORDER=$(curl -s -X POST http://localhost:8088/api/orders -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"customerId":"c-1","currency":"EUR","lines":[{"sku":"SKU-1","quantity":2,"unitPriceCents":1500}]}' | jq -r .order.id)
sleep 2; curl -s http://localhost:8088/api/orders/$ORDER -H "Authorization: Bearer $TOKEN"     # status CONFIRMED
curl -s -X POST http://localhost:8088/api/orders/$ORDER/payments -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"amountCents":3000,"method":"CARD"}'
curl -s http://localhost:8088/api/kafka/dlq -H "Authorization: Bearer $ADMIN"
```

### Message format

```json
{ "eventId": "8a6f…", "eventType": "order.created", "version": 1, "occurredAt": "2024-05-01T10:00:00Z",
  "aggregateType": "Order", "aggregateId": "3c1e…",
  "data": { "orderId": "3c1e…", "customerId": "c-1", "totalCents": 3000, "currency": "EUR", "lines": [ … ] } }
```
Headers: `eventId`, `eventType`, `eventVersion`, `contentType`. Key: aggregate id.

## Project layout

`src/main/java/com/reference/...`: domain/ (orders, outbox, processed events, event log, dead letters) · application/ (services, OutboxPublisher, IdempotentConsumer, DeadLetterService) · messaging/ (envelope, codec, listeners) · config/KafkaConfig · api/

## Tests

```bash
mvn test      # unit tests
mvn verify    # + integration tests, needs Docker
```

Unit: envelope codec and v1→v2 upcasting. Integration (Testcontainers Kafka + PostgreSQL): outbox → consumer → order status, payments, duplicate delivery, permanent and transient failures to the DLT, poison message, legacy events.

## More documentation

| Document | Contents |
|---|---|
| [**User guide**](USER_GUIDE.md) | Step-by-step scenarios for beginners and a full reference of every endpoint, input rule, response and error |
| [Architecture](docs/ARCHITECTURE.md) | Components, sequence diagram, design decisions |
| [Security](docs/SECURITY.md) | Authentication, authorization matrix, threats and mitigations, production checklist |
| [Deployment](docs/DEPLOYMENT.md) | Docker, Compose, Kubernetes, configuration reference, health and metrics |
| [Troubleshooting](docs/TROUBLESHOOTING.md) | Symptoms, causes and fixes |
| Swagger UI | http://localhost:8088/swagger-ui.html (when running) |
