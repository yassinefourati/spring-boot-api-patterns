# User guide — 08 · Kafka Event-Driven Flow

An order workflow driven by Kafka events. You call simple REST endpoints; behind them, events travel through Kafka to consumers that confirm orders, record payments and send welcome e-mails. Admin endpoints let you see every event and fix the ones that failed.

**Two ways to read this guide**

- **New to APIs?** Read [Part 1 — Basics](#part-1--basics-read-this-first-if-you-are-new-to-apis), then follow the step-by-step
  scenarios in Part 2. Copy each command into a terminal as you go.
- **Developer?** Jump to Part 3, the reference: every endpoint, every input rule, every response and error, with an
  example for each case.

## Contents

1. [Part 1 — Basics](#part-1--basics-read-this-first-if-you-are-new-to-apis)
2. [Part 2 — How the flow works](#part-2--how-the-flow-works)
3. [Part 3 — Scenarios](#part-3--scenarios)
4. [Part 4 — Endpoint reference](#part-4--endpoint-reference)
5. [Part 5 — Event reference](#part-5--event-reference)
6. [Part 6 — Errors and FAQ](#part-6--errors-and-faq)

## Part 1 — Basics (read this first if you are new to APIs)

### 1.1 What you need

| Tool | Why | Get it |
|---|---|---|
| Docker Desktop | Starts the service and its database with one command | docker.com |
| A terminal | To run the examples. macOS/Linux: the built-in terminal. Windows: **Git Bash** or **WSL** (the examples use bash syntax; PowerShell's `curl` behaves differently) | built in / git-scm.com |
| `curl` | Sends HTTP requests; every example in this guide uses it | built in on macOS/Linux, included in Git Bash |
| `jq` (optional) | Pretty-prints JSON and extracts values such as the token | jqlang.github.io/jq |


Prefer clicking to typing? Open **Swagger UI** at http://localhost:8088/swagger-ui.html: every endpoint is listed with a
**Try it out** button. Click **Authorize** first and paste your token (see 1.3).
**See the events themselves** in Kafka UI: http://localhost:8080 → *Topics* → `order.created` → *Messages*.

### 1.2 Start the service

From this project's folder:

```bash
docker compose -f docker/docker-compose.yml up --build
```

Wait until the log shows `Started ...Application`. Check it is alive:

```bash
curl http://localhost:8088/actuator/health
# {"status":"UP"}
```

Stop it with `Ctrl+C` (add `-d` to run it in the background, and `docker compose -f docker/docker-compose.yml down` to stop).

### 1.3 Log in and get a token

Almost every call needs a **token**: a long string that proves who you are. You get it by sending a username and
password once, then you attach it to every request in the `Authorization` header.

```bash
curl -s -X POST http://localhost:8088/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}'
```

Response `200`:

```json
{ "accessToken": "eyJhbGciOiJIUzI1NiJ9…", "tokenType": "Bearer", "expiresAt": "2026-12-21T18:45:00Z" }
```

Save it in a variable so the other examples can use it (one for a normal user, one for an admin):

```bash
TOKEN=$(curl -s -X POST http://localhost:8088/api/v1/auth/token -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}' | jq -r .accessToken)
ADMIN=$(curl -s -X POST http://localhost:8088/api/v1/auth/token -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"Admin@123!"}' | jq -r .accessToken)
```

Then send it with every call: `-H "Authorization: Bearer $TOKEN"`.

| Login problem | Response |
|---|---|
| Wrong username or password | `401` `authentication-failed` |
| Missing username or password | `400` `validation-error` |
| More than 5 attempts in a minute | `429` |

The token is valid for **15 minutes**. When it expires you get `401` — just log in again.

**Who can do what** — every user has one or more **roles**. In the reference sections below, "Who" says which role an
endpoint needs:

| User | Password | Roles |
|---|---|---|
| `admin` | `Admin@123!` | ADMIN, USER |
| `alice` | `Alice@123!` | USER |
| `bob` | `Bob@123!` | USER |

### 1.4 Reading a response

Every response has a **status code** (a number) and usually a **JSON body**.

| Code | Meaning | What to do |
|---|---|---|
| `200 OK` | Worked; the body has the result | — |
| `201 Created` | Something new was created; the `Location` header has its URL | Keep the `id` from the body |
| `202 Accepted` | Accepted for processing in the background | Check the result later (the reference says how) |
| `204 No Content` | Worked; nothing to return (typical for delete) | — |
| `400 Bad Request` | Your input is wrong (missing field, bad format) | Read `errors` in the body: it lists each wrong field |
| `401 Unauthorized` | No token, wrong/expired token, or wrong password | Log in again; check the `Authorization: Bearer …` header |
| `403 Forbidden` | Valid token, but your role is not allowed | Use an account with the right role |
| `404 Not Found` | That id/path does not exist (or is not yours) | Check the id |
| `409 Conflict` | Clashes with existing data (duplicate, changed by someone else, wrong state) | Read `detail`; reload and retry if it was a concurrent change |
| `413 Content Too Large` | Body/file too big | Send less |
| `415 Unsupported Media Type` | Wrong `Content-Type` or file type | Use the type the endpoint expects |
| `422 Unprocessable Content` | Input is well-formed but breaks a business rule | Read `detail` / `errorCode` |
| `429 Too Many Requests` | Rate limit hit | Wait the seconds in the `Retry-After` header |
| `500 Internal Server Error` | Bug or outage on the server | Retry later; give the `traceId` to support |
| `503 Service Unavailable` | A dependency (broker, scanner, storage) is down | Retry later |

**Error body** — every error looks like this (standard "Problem Details" format, RFC 9457):

```json
{
  "type": "https://api.reference.com/errors/validation-error",
  "title": "Validation Failed",
  "status": 400,
  "detail": "One or more fields are invalid",
  "instance": "/api/…",
  "errors": { "email": "must be a well-formed email address" },
  "timestamp": "2026-12-21T18:30:00Z",
  "traceId": "6f1c…"
}
```

`title` and `detail` are for humans, `type` (and `errorCode` where present) are stable for programs, `errors` appears
only for validation problems, `traceId` identifies the request in the server logs.

### 1.5 Limits that apply to everyone

| Limit | Value | Response when exceeded |
|---|---|---|
| Login attempts | 5 per minute per client | `429` + `Retry-After` |
| All other calls | 100 per minute per client | `429` + `Retry-After` |
| Token lifetime | 15 minutes | `401` |

Every response also carries `X-RateLimit-Remaining` so you can see how many calls you have left this minute.


## Part 2 — How the flow works

```
POST /api/orders ──▶ order saved + event written to the "outbox" (one database transaction)
                          │  (within ~1 s)
                          ▼
                    Kafka topic order.created ──▶ fulfilment consumer ──▶ order becomes CONFIRMED (or REJECTED)
POST /api/orders/{id}/payments ──▶ payment.completed ──▶ fulfilment consumer ──▶ order becomes PAID
POST /api/events/users ──▶ user.created ──▶ notifications consumer ──▶ "welcome e-mail" (logged)
```

Things to know:

- **Asynchronous**: the REST call answers immediately; the status changes a moment later. Poll `GET /api/orders/{id}`.
- **Never lost**: an event is saved together with the business change, then published. If Kafka is down, events wait
  in the outbox and go out when it is back.
- **Never processed twice**: every event has an `eventId`; consumers remember which ids they handled. A repeated
  delivery is logged as `DUPLICATE` and skipped.
- **Failures**: a temporary problem is retried 3 times with growing pauses; a permanent problem (bad data) is not
  retried. Either way the event moves to a **dead-letter topic** (`order.created.DLT` …), is recorded, and waits for an
  admin to **replay** or **discard** it. The next events keep flowing.

---

## Part 3 — Scenarios

### Scenario A — Place an order and watch it get confirmed

```bash
R=$(curl -s -X POST http://localhost:8088/api/orders -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"customerId":"c-1001","currency":"EUR","lines":[{"sku":"BOOK-1","quantity":2,"unitPriceCents":1500},{"sku":"PEN-1","quantity":1,"unitPriceCents":250}]}')
echo "$R" | jq .
ORDER=$(echo "$R" | jq -r .order.id)
```

```json
{ "order": { "id": "3c1e…", "customerId": "c-1001", "totalCents": 3250, "currency": "EUR", "status": "CREATED", … },
  "eventId": "8a6f…" }
```

```bash
sleep 2; curl -s http://localhost:8088/api/orders/$ORDER -H "Authorization: Bearer $TOKEN" | jq .status
# "CONFIRMED"
```

Orders over 1,000,000.00 are automatically `REJECTED` by the consumer (a business decision, not an error).

### Scenario B — Pay for the order

```bash
curl -s -X POST http://localhost:8088/api/orders/$ORDER/payments -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"amountCents":3250,"method":"CARD"}'
# 202 {"eventId":"…"}
sleep 2; curl -s http://localhost:8088/api/orders/$ORDER -H "Authorization: Bearer $TOKEN" | jq .status
# "PAID"
```

The amount must equal the order total (`400` otherwise); paying twice or paying a rejected order → `409`.
Payment events use the order id as Kafka key, so they are always processed **after** that order's `order.created`.

### Scenario C — A consumer has a temporary outage

```bash
curl -s -X POST http://localhost:8088/api/orders -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"customerId":"flaky-42","currency":"EUR","lines":[{"sku":"X","quantity":1,"unitPriceCents":100}]}'
```

`flaky-…` customers simulate an inventory service that is down: the consumer fails, retries 3 times (0.5 s, 1 s, 2 s),
then the event goes to `order.created.DLT`. The order stays `CREATED`.

```bash
curl -s 'http://localhost:8088/api/kafka/dlq?status=NEW' -H "Authorization: Bearer $ADMIN" | jq '.content[] | {id, originalTopic, key, exceptionClass, exceptionMessage}'
```

### Scenario D — Bad data that can never succeed

Use a customer id starting with `invalid-`. The consumer rejects it as permanently invalid: **no retries**, straight
to the DLT. Typical real-life causes: malformed JSON, unknown event version, a reference to something that doesn't exist.

### Scenario E — Fix and replay, or discard

```bash
curl -s http://localhost:8088/api/kafka/dlq/<id> -H "Authorization: Bearer $ADMIN" | jq .payload     # inspect the original message
curl -s -X POST http://localhost:8088/api/kafka/dlq/<id>/replay -H "Authorization: Bearer $ADMIN"     # after fixing the cause
curl -s -X POST 'http://localhost:8088/api/kafka/dlq/replay-all?topic=order.created' -H "Authorization: Bearer $ADMIN"
curl -s -X POST http://localhost:8088/api/kafka/dlq/<id>/discard -H "Authorization: Bearer $ADMIN"    # will never work → close it
curl -s http://localhost:8088/api/kafka/dlq/stats -H "Authorization: Bearer $ADMIN"
# {"order.created":{"DISCARDED":1,"REPLAYED":1}}   (statuses with no entries are left out)
```

Replay sends the original message to its original topic. If the cause is not fixed it will land in the DLT again (as a
new entry). Each entry can be resolved only once (`409` the second time).

### Scenario F — Old and new event versions side by side

```bash
curl -s -X POST http://localhost:8088/api/events/users -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"email":"ada@example.com","firstName":"Ada","lastName":"Lovelace"}'          # version 2
curl -s -X POST http://localhost:8088/api/events/users/legacy -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"email":"grace@example.com","name":"Grace Brewster Hopper"}'               # version 1
curl -s 'http://localhost:8088/api/kafka/event-log?topic=user.created' -H "Authorization: Bearer $ADMIN" | jq '.content[] | {eventId, version, status}'
```

Both are processed: the consumer converts version 1 (`name`) into version 2 (`firstName` = "Grace", `lastName` =
"Brewster Hopper") before handling it, so the event log shows `version: 2` for both. This is how producers and consumers can be upgraded at different times.

### Scenario G — Operations checks

```bash
curl -s http://localhost:8088/api/kafka/outbox/stats -H "Authorization: Bearer $ADMIN"          # {"PENDING":0,"PUBLISHED":12,"FAILED":0}
curl -s 'http://localhost:8088/api/kafka/outbox?status=FAILED' -H "Authorization: Bearer $ADMIN" | jq .
curl -s -X POST http://localhost:8088/api/kafka/outbox/<id>/retry -H "Authorization: Bearer $ADMIN"   # FAILED → PENDING
curl -s http://localhost:8088/actuator/health -H "Authorization: Bearer $ADMIN" | jq .components.kafkaPipeline
```

---

## Part 4 — Endpoint reference

### Business endpoints — any logged-in user

| Method & path | Input | Success | Errors |
|---|---|---|---|
| `POST /api/orders` | `customerId` (required, ≤100) · `currency` (3 letters) · `lines` 1–100 × `{sku (≤64), quantity > 0, unitPriceCents ≥ 0}` | `201` + `Location`, `{order, eventId}` | `400` fields · `401` |
| `GET /api/orders/{id}` | — | `200 {id, customerId, totalCents, currency, status, createdAt, updatedAt}` | `400` bad UUID · `404` |
| `POST /api/orders/{id}/payments` | `amountCents` (= order total) · `method` `CARD\|SEPA\|PAYPAL` | `202 {eventId}` | `400` wrong amount/method · `404` · `409` already paid / rejected |
| `POST /api/events/users` | `email` (valid) · `firstName` (≤100) · `lastName` (optional) | `202 {eventId, version:2}` | `400` |
| `POST /api/events/users/legacy` | `email` · `name` (≤200) | `202 {eventId, version:1}` | `400` |

Order status values: `CREATED` (saved, event pending/processing) → `CONFIRMED` or `REJECTED` → `PAID`.

### Operations — ADMIN

| Method & path | Input | Success | Errors |
|---|---|---|---|
| `GET /api/kafka/outbox` | `status` `PENDING\|PUBLISHED\|FAILED`, `page`, `size` ≤100 | page `{id, topic, key, eventType, version, status, attempts, lastError, createdAt, publishedAt}` | `400` |
| `GET /api/kafka/outbox/stats` | — | counts per status | — |
| `POST /api/kafka/outbox/{id}/retry` | — | `200` row back to `PENDING` | `404` · `409` not FAILED |
| `GET /api/kafka/event-log` | `topic`, `page`, `size` | page `{eventId, topic, position, key, eventType, version, consumerGroup, status: PROCESSED\|DUPLICATE, receivedAt}` | — |
| `GET /api/kafka/dlq` | `status` `NEW\|REPLAYED\|DISCARDED`, `page`, `size` | page `{id, originalTopic, key, eventType, exceptionClass, exceptionMessage, status, replayCount, receivedAt, resolvedAt, dltPosition}` | — |
| `GET /api/kafka/dlq/stats` | — | `{topic: {status: count}}` | — |
| `GET /api/kafka/dlq/{id}` | — | entry + `payload` | `404` |
| `POST /api/kafka/dlq/{id}/replay` | — | `202` entry (status REPLAYED) | `404` · `409` already resolved · `409` Kafka unavailable |
| `POST /api/kafka/dlq/replay-all` | `topic` optional | `202 {replayed}` | — |
| `POST /api/kafka/dlq/{id}/discard` | — | `200` entry (status DISCARDED) | `404` · `409` already resolved |

---

## Part 5 — Event reference

Every message value is an envelope; the message **key** is the aggregate id (order id or user id).

```json
{ "eventId": "8a6f…", "eventType": "order.created", "version": 1, "occurredAt": "2026-12-21T18:30:00Z",
  "aggregateType": "Order", "aggregateId": "3c1e…", "data": { … } }
```

Headers: `eventId`, `eventType`, `eventVersion`, `contentType` (and `replayedFromDlt` on replays).

| Topic | Version | `data` | Consumer group → effect |
|---|---|---|---|
| `order.created` | 1 | `orderId, customerId, totalCents, currency, lines[{sku, quantity, unitPriceCents}]` | `fulfilment` → CONFIRMED / REJECTED |
| `payment.completed` | 1 | `paymentId, orderId, amountCents, currency, method` | `fulfilment` → PAID |
| `user.created` | 2 (current) | `userId, email, firstName, lastName` | `notifications` → welcome e-mail |
| `user.created` | 1 (legacy) | `userId, email, name` | upcast to v2 first |

Each topic has a dead-letter twin `<topic>.DLT` (same partitions) with Spring Kafka's failure headers
(`kafka_dlt-original-topic`, `kafka_dlt-exception-fqcn`, `kafka_dlt-exception-message`, …).

---

## Part 6 — Errors and FAQ

**My order stays CREATED.** Either the consumer has not run yet (wait 1–2 s), or the event failed: look in
`/api/kafka/dlq`. If `outbox/stats` shows `PENDING` rising, Kafka is unreachable.

**Is an event ever delivered twice?** Kafka may deliver twice (e.g. after a crash); the consumer recognises the
`eventId` and logs `DUPLICATE` instead of repeating the work.

**What is the difference between retry and replay?** *Retry* happens automatically within seconds for temporary
problems. *Replay* is a manual action on dead letters after you fixed the cause.

**Can I publish my own events directly to Kafka?** Yes, as long as you use the envelope above with a new `eventId`.
Invalid messages are dead-lettered without blocking the topic.

