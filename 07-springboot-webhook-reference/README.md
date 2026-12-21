# 07 · Webhooks (incoming and outgoing)

Signed outgoing webhooks with retries and a dead-letter queue, and verified, idempotent receivers for GitHub, Stripe and partner webhooks.

Part of the [Spring API reference collection](../README.md) — Java 21, Spring Boot 3.3, PostgreSQL + Flyway,
JWT security, Problem Details errors, OpenAPI, Micrometer/Prometheus, Testcontainers, Docker and Kubernetes.

## What it shows

**Outgoing**
- Register endpoints (URL, events or `*`); the signing secret is generated server-side and shown once; rotate any time
- Publishing an event creates one delivery row per subscribed endpoint in the caller's transaction (outbox), then a worker POSTs them
- Each request is signed: `X-Webhook-Signature: sha256=HMAC(secret, timestamp + "." + body)` plus `X-Webhook-Timestamp`, `X-Webhook-Id`, `X-Webhook-Event-Id`, `X-Webhook-Event`, `X-Webhook-Attempt`
- **Retries** with exponential backoff and jitter (10 s × 3ⁿ, max 1 h, `Retry-After` respected) for 5xx/408/429/network errors; other 4xx are final; **410 Gone deactivates** the endpoint
- After the last attempt the delivery is **DEAD** and copied to the **dead-letter queue**; replay one or all after fixing the receiver
- Workers claim rows with `FOR UPDATE SKIP LOCKED` and a lease, so several instances can deliver in parallel safely
- **SSRF protection** at registration *and* before every attempt (DNS rebinding); redirects are never followed

**Incoming**
- GitHub (`X-Hub-Signature-256`), Stripe (`Stripe-Signature` with timestamp tolerance and secret rotation), generic partners (`X-Webhook-Signature` + timestamp) — constant-time comparison
- Stored once per provider event id: provider retries get **200 duplicate**, not a second processing
- Processing is separate from receipt: a processing bug never rejects (and loses) the event; failures can be re-run
- Bridges provider events to outgoing events (e.g. Stripe `payment_intent.succeeded` → `payment.processed`)

## Quick start

```bash
docker compose -f docker/docker-compose.yml up --build      # app + postgres
```

| What | URL |
|---|---|
| Management API + Swagger | http://localhost:8087/swagger-ui.html |
| Receivers | `POST /webhooks/incoming/github`, `/stripe`, `/{source}` |

Get a token with `POST /api/v1/auth/token`, then send `Authorization: Bearer <token>`.

| User | Password | Roles |
|---|---|---|
| `admin` | `Admin@123!` | ADMIN, USER |
| `alice` | `Alice@123!` | USER |
| `bob` | `Bob@123!` | USER |

Passwords come from `ADMIN_PASSWORD`, `ALICE_PASSWORD`, `BOB_PASSWORD` (defaults above). They are for local use only.

## API

### Endpoints (management: ADMIN)

| Method | Path | Purpose |
|---|---|---|
| POST | `/api/webhooks/endpoints` | register (`name`, `url`, `events`) → secret returned once |
| GET / PATCH / DELETE | `/api/webhooks/endpoints/{id}` | read (secret masked), update (`active=false` pauses), delete |
| POST | `/api/webhooks/endpoints/{id}/rotate-secret` | new secret (returned once) |
| POST | `/api/webhooks/endpoints/{id}/test` | send `webhook.ping` |
| POST | `/api/webhooks/events` | publish `{"type":"order.completed","data":{…}}` |
| GET | `/api/webhooks/deliveries?endpointId=&eventId=&status=` | delivery history |
| GET | `/api/webhooks/deliveries/stats` | counts per status + DLQ |
| POST | `/api/webhooks/deliveries/{id}/redeliver` | send again (same event id) |
| GET / POST / DELETE | `/api/webhooks/dlq`, `/dlq/{id}/retry`, `/dlq/retry-all`, `/dlq/{id}` | dead-letter queue |
| GET / POST | `/api/webhooks/incoming-events`, `/{id}/reprocess` | received provider events |

### Example

```bash
TOKEN=$(curl -s -X POST http://localhost:8087/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}' | jq -r .accessToken)
ADMIN=$(curl -s -X POST http://localhost:8087/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"Admin@123!"}' | jq -r .accessToken)
```

```bash
# 1. Register an endpoint (use https://webhook.site for a quick public receiver)
curl -s -X POST http://localhost:8087/api/webhooks/endpoints -H "Authorization: Bearer $ADMIN" \
  -H 'Content-Type: application/json' \
  -d '{"name":"orders","url":"https://webhook.site/<your-id>","events":["order.completed"]}'
# → {"id":"…","secret":"whsec_…", …}   keep the secret: it is not shown again

# 2. Publish an event
curl -s -X POST http://localhost:8087/api/webhooks/events -H "Authorization: Bearer $ADMIN" \
  -H 'Content-Type: application/json' -d '{"type":"order.completed","data":{"orderId":"o-1","total":42}}'
```

### Verifying our signature on the receiving side

```python
expected = hmac.new(secret.encode(), f"{timestamp}.{raw_body}".encode(), hashlib.sha256).hexdigest()
ok = hmac.compare_digest("sha256=" + expected, request.headers["X-Webhook-Signature"]) \
     and abs(time.time() - int(timestamp)) < 300
```

De-duplicate on `X-Webhook-Event-Id`: redeliveries reuse it.

## Project layout

`src/main/java/com/reference/...`: domain/ (endpoints, deliveries, dead letters, incoming events) · application/ (EndpointService, EventPublisher, DeliveryWorker, DeliveryService, IncomingWebhookService) · api/ · infrastructure/security (HMAC, SSRF)

## Tests

```bash
mvn test      # unit tests
mvn verify    # + integration tests, needs Docker
```

Unit: signature verification, SSRF rules. Integration (WireMock receiver + Testcontainers PostgreSQL): signed delivery, routing by event type, retries → DLQ → replay, 410 handling, SSRF on registration, GitHub/Stripe verification and idempotency.

## More documentation

| Document | Contents |
|---|---|
| [**User guide**](USER_GUIDE.md) | Step-by-step scenarios for beginners and a full reference of every endpoint, input rule, response and error |
| [Architecture](docs/ARCHITECTURE.md) | Components, sequence diagram, design decisions |
| [Security](docs/SECURITY.md) | Authentication, authorization matrix, threats and mitigations, production checklist |
| [Deployment](docs/DEPLOYMENT.md) | Docker, Compose, Kubernetes, configuration reference, health and metrics |
| [Troubleshooting](docs/TROUBLESHOOTING.md) | Symptoms, causes and fixes |
| Swagger UI | http://localhost:8087/swagger-ui.html (when running) |
