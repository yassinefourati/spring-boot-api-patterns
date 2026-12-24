# 09 · RabbitMQ Messaging Patterns

Direct, topic, fanout and headers exchanges, request/reply, publisher confirms, manual acks, delayed retries and a parking lot.

Part of the [Spring API reference collection](../README.md) — Java 21, Spring Boot 4.2, PostgreSQL + Flyway,
JWT security, Problem Details errors, OpenAPI, Micrometer/Prometheus, Testcontainers, Docker and Kubernetes.

## What it shows

- **Direct** `orders.direct` → `orders.q`, with **delayed retries** through a TTL queue (`orders.retry.q`, no plugin needed) and a retry count taken from the broker's `x-death` header
- **Topic** `notifications.topic` with keys `notify.<channel>.<severity>` → email, SMS and a `*.critical` queue
- **Fanout** `broadcast.fanout` → two durable service queues plus one auto-delete queue per running instance
- **Headers** `reports.headers`: `x-match=all` (format=pdf AND priority=high) and `x-match=any` (department=finance OR format=csv)
- **Request/reply** `rpc.direct` → price quote with direct reply-to and a timeout (504 when nobody answers)
- **Reliable publishing**: persistent messages, `messageId` on every message, publisher confirms awaited; **unroutable messages are returned** and reported as 422
- **Manual acks** after the DB transaction commits; **idempotent consumers** (processed message ids)
- **Parking lot**: permanent failures and exhausted retries are parked, recorded in the DB, and can be replayed or discarded

## Quick start

```bash
docker compose -f docker/docker-compose.yml up --build      # app + postgres + rabbitmq
```

| What | URL |
|---|---|
| API + Swagger | http://localhost:8089/swagger-ui.html |
| RabbitMQ management | http://localhost:15672 (guest / guest) |

Get a token with `POST /api/v1/auth/token`, then send `Authorization: Bearer <token>`.

| User | Password | Roles |
|---|---|---|
| `admin` | `Admin@123!` | ADMIN, USER |
| `alice` | `Alice@123!` | USER |
| `bob` | `Bob@123!` | USER |

Passwords come from `ADMIN_PASSWORD`, `ALICE_PASSWORD`, `BOB_PASSWORD` (defaults above). They are for local use only.

## API

### Endpoints

| Method | Path | Who | Exchange type |
|---|---|---|---|
| POST | `/api/messages/orders` | user | direct (+ retries). `customerId` `flaky-…` = transient failure, `invalid-…` = permanent |
| POST | `/api/messages/notifications` | user | topic. `channel` email/sms/push (push has no queue → 422), `severity` info/warning/critical |
| POST | `/api/messages/broadcast` | user | fanout |
| POST | `/api/messages/reports` | user | headers |
| POST | `/api/messages/rpc/price` | user | request/reply (`SKU-1`, `SKU-2`, `SKU-3`) |
| GET | `/api/rabbitmq/queues` | ADMIN | depth and consumers per queue |
| GET | `/api/rabbitmq/log?queue=` | ADMIN | PROCESSED / DUPLICATE / RETRYING / PARKED per message |
| GET / POST | `/api/rabbitmq/parking`, `/parking/{id}/replay`, `/parking/replay-all`, `/parking/{id}/discard` | ADMIN | parking lot |
| POST | `/api/rabbitmq/publish` | ADMIN | raw publish to any exchange/key |

Publish responses: **202** `{messageId, routed:true}` once the broker confirmed and at least one queue received it; **422** when confirmed but unroutable; **503** when the broker did not confirm.

### Example

```bash
TOKEN=$(curl -s -X POST http://localhost:8089/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}' | jq -r .accessToken)
ADMIN=$(curl -s -X POST http://localhost:8089/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"Admin@123!"}' | jq -r .accessToken)
```

```bash
curl -s -X POST http://localhost:8089/api/messages/notifications -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"channel":"sms","severity":"critical","recipient":"+33123456","text":"DB down"}'
# → delivered to notifications.sms.q AND notifications.critical.q

curl -s -X POST http://localhost:8089/api/messages/rpc/price -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"sku":"SKU-1","quantity":10}'
# → {"sku":"SKU-1","quantity":10,"unitPriceCents":1999,"totalCents":18990,…}

curl -s -X POST http://localhost:8089/api/messages/orders -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"customerId":"flaky-1","amountCents":500,"currency":"EUR"}'
sleep 20; curl -s http://localhost:8089/api/rabbitmq/parking -H "Authorization: Bearer $ADMIN"
```

## Project layout

`src/main/java/com/reference/...`: domain/ (message log, processed messages, parked messages) · application/ (ConsumerSupport, MessagingService, ParkingLotService) · messaging/ (Topology, Publisher, listeners) · config/ (topology, listener factories) · api/

## Tests

```bash
mvn test      # unit tests
mvn verify    # + integration tests, needs Docker
```

Integration (Testcontainers RabbitMQ + PostgreSQL): direct with TTL retries and parking, idempotency, topic/fanout/headers routing, unroutable 422, RPC, authorization.

## More documentation

| Document | Contents |
|---|---|
| [**User guide**](USER_GUIDE.md) | Step-by-step scenarios for beginners and a full reference of every endpoint, input rule, response and error |
| [Architecture](docs/ARCHITECTURE.md) | Components, sequence diagram, design decisions |
| [Security](docs/SECURITY.md) | Authentication, authorization matrix, threats and mitigations, production checklist |
| [Deployment](docs/DEPLOYMENT.md) | Docker, Compose, Kubernetes, configuration reference, health and metrics |
| [Troubleshooting](docs/TROUBLESHOOTING.md) | Symptoms, causes and fixes |
| Swagger UI | http://localhost:8089/swagger-ui.html (when running) |
