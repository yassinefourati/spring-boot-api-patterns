# User guide — 09 · RabbitMQ Messaging Patterns

Send messages through RabbitMQ using every routing style it offers — direct, topic, fanout, headers and request/reply — and see how failures are retried and parked for later. You call REST endpoints; the service publishes to RabbitMQ and its own consumers process the messages.

**Two ways to read this guide**

- **New to APIs?** Read [Part 1 — Basics](#part-1--basics-read-this-first-if-you-are-new-to-apis), then follow the step-by-step
  scenarios in Part 2. Copy each command into a terminal as you go.
- **Developer?** Jump to Part 3, the reference: every endpoint, every input rule, every response and error, with an
  example for each case.

## Contents

1. [Part 1 — Basics](#part-1--basics-read-this-first-if-you-are-new-to-apis)
2. [Part 2 — Key ideas](#part-2--key-ideas)
3. [Part 3 — Scenarios](#part-3--scenarios)
4. [Part 4 — Endpoint reference](#part-4--endpoint-reference)
5. [Part 5 — Routing reference](#part-5--routing-reference)
6. [Part 6 — Errors and FAQ](#part-6--errors-and-faq)

## Part 1 — Basics (read this first if you are new to APIs)

### 1.1 What you need

| Tool | Why | Get it |
|---|---|---|
| Docker Desktop | Starts the service and its database with one command | docker.com |
| A terminal | To run the examples. macOS/Linux: the built-in terminal. Windows: **Git Bash** or **WSL** (the examples use bash syntax; PowerShell's `curl` behaves differently) | built in / git-scm.com |
| `curl` | Sends HTTP requests; every example in this guide uses it | built in on macOS/Linux, included in Git Bash |
| `jq` (optional) | Pretty-prints JSON and extracts values such as the token | jqlang.github.io/jq |


Prefer clicking to typing? Open **Swagger UI** at http://localhost:8089/swagger-ui.html: every endpoint is listed with a
**Try it out** button. Click **Authorize** first and paste your token (see 1.3).
**See the broker** in the RabbitMQ management UI: http://localhost:15672 (guest / guest) → *Exchanges* and *Queues*.

### 1.2 Start the service

From this project's folder:

```bash
docker compose -f docker/docker-compose.yml up --build
```

Wait until the log shows `Started ...Application`. Check it is alive:

```bash
curl http://localhost:8089/actuator/health
# {"status":"UP"}
```

Stop it with `Ctrl+C` (add `-d` to run it in the background, and `docker compose -f docker/docker-compose.yml down` to stop).

### 1.3 Log in and get a token

Almost every call needs a **token**: a long string that proves who you are. You get it by sending a username and
password once, then you attach it to every request in the `Authorization` header.

```bash
curl -s -X POST http://localhost:8089/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}'
```

Response `200`:

```json
{ "accessToken": "eyJhbGciOiJIUzI1NiJ9…", "tokenType": "Bearer", "expiresAt": "2026-12-21T18:45:00Z" }
```

Save it in a variable so the other examples can use it (one for a normal user, one for an admin):

```bash
TOKEN=$(curl -s -X POST http://localhost:8089/api/v1/auth/token -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}' | jq -r .accessToken)
ADMIN=$(curl -s -X POST http://localhost:8089/api/v1/auth/token -H 'Content-Type: application/json' \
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


## Part 2 — Key ideas

| Term | Meaning |
|---|---|
| **Exchange** | The post office: receives every message and decides which queue(s) get a copy |
| **Queue** | A mailbox read by a consumer |
| **Routing key** | The "address" on the message (e.g. `notify.sms.critical`) |
| **Binding** | A rule linking an exchange to a queue ("give me everything matching `notify.sms.#`") |
| **Ack** | The consumer saying "done"; only then does RabbitMQ delete the message |
| **Parking lot** | Where messages go when they can't be processed, so they don't block the others |

What a publish response means:

| Status | Body | Meaning |
|---|---|---|
| `202` | `{"messageId":"…","exchange":"…","routingKey":"…","routed":true}` | RabbitMQ confirmed it stored the message in at least one queue |
| `422` | same, `"routed": false` | RabbitMQ accepted it, but **no queue** matched — nobody will process it |
| `503` | Problem Details | RabbitMQ did not confirm (down, overloaded) — try again |

Keep the `messageId`: it lets you find what happened to the message in `/api/rabbitmq/log`.

---

## Part 3 — Scenarios

### Scenario A — Direct: send an order to its queue

```bash
curl -s -X POST http://localhost:8089/api/messages/orders -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"customerId":"c-1","amountCents":4990,"currency":"EUR"}'
# 202 {"messageId":"0f2…","exchange":"orders.direct","routingKey":"order.created","routed":true}

curl -s 'http://localhost:8089/api/rabbitmq/log?queue=orders.q' -H "Authorization: Bearer $ADMIN" | jq '.content[0]'
# {"messageId":"0f2…","queue":"orders.q","status":"PROCESSED","attempt":1,…}
```

### Scenario B — Topic: one notification, several interested queues

```bash
curl -s -X POST http://localhost:8089/api/messages/notifications -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"channel":"email","severity":"info","recipient":"ada@example.com","text":"Welcome!"}'
# key notify.email.info  → notifications.email.q

curl -s -X POST http://localhost:8089/api/messages/notifications -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"channel":"sms","severity":"critical","recipient":"+14165550100","text":"Database down"}'
# key notify.sms.critical → notifications.sms.q AND notifications.critical.q (on-call paging)

curl -s -X POST http://localhost:8089/api/messages/notifications -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"channel":"push","severity":"info","text":"No queue listens to push"}'
# 422 … "routed": false
```

### Scenario C — Fanout: tell every service at once

```bash
curl -s -X POST http://localhost:8089/api/messages/broadcast -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"type":"price-list-updated","text":"v42"}'
```

`broadcast.cache.q`, `broadcast.search.q` and one private queue **per running instance** each get a copy (use the last
one for things every instance must do, like clearing its local cache).

### Scenario D — Headers: route by attributes instead of a key

```bash
# format=pdf AND priority=high → reports.urgent-pdf.q
curl -s -X POST http://localhost:8089/api/messages/reports -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"title":"Board pack Q4","format":"pdf","priority":"high"}'
# department=finance OR format=csv → reports.finance.q
curl -s -X POST http://localhost:8089/api/messages/reports -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"title":"Ledger export","format":"csv"}'
# matches nothing (pdf but not high priority, not finance) → 422
curl -s -X POST http://localhost:8089/api/messages/reports -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"title":"Draft","format":"pdf","priority":"low"}'
```

### Scenario E — Request/reply: ask a question over RabbitMQ

```bash
curl -s -X POST http://localhost:8089/api/messages/rpc/price -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"sku":"SKU-1","quantity":10}'
# {"sku":"SKU-1","quantity":10,"unitPriceCents":1999,"totalCents":18990,"quotedAt":"…","error":null}
```

The service waits up to 5 s for the answer. Catalogue: `SKU-1` 19.99, `SKU-2` 49.50, `SKU-3` 129.00. Discounts: 5 %
from 10 units, 10 % from 100. Unknown SKU → `404`; no answer in time → `504`.

### Scenario F — A failing order is retried, then parked

```bash
curl -s -X POST http://localhost:8089/api/messages/orders -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"customerId":"flaky-7","amountCents":100,"currency":"EUR"}'
```

`flaky-…` simulates a payment gateway timeout. The message is retried every 5 s (4 deliveries in total), then
**parked**. Watch it:

```bash
curl -s 'http://localhost:8089/api/rabbitmq/log?queue=orders.q' -H "Authorization: Bearer $ADMIN" \
  | jq '.content[] | select(.messageId=="<id>") | {status, attempt, error}'
# RETRYING 1 → RETRYING 2 → RETRYING 3 → PARKED 4
curl -s http://localhost:8089/api/rabbitmq/parking -H "Authorization: Bearer $ADMIN" | jq .
```

A customer id starting with `invalid-` (or an amount ≤ 0) is a **permanent** error: parked on the first attempt, no retries.

### Scenario G — Replay or discard parked messages

```bash
curl -s http://localhost:8089/api/rabbitmq/parking/<id> -H "Authorization: Bearer $ADMIN" | jq .     # reason + original payload
curl -s -X POST http://localhost:8089/api/rabbitmq/parking/<id>/replay -H "Authorization: Bearer $ADMIN"
curl -s -X POST http://localhost:8089/api/rabbitmq/parking/replay-all -H "Authorization: Bearer $ADMIN"
curl -s -X POST http://localhost:8089/api/rabbitmq/parking/<id>/discard -H "Authorization: Bearer $ADMIN"
```

Replay re-publishes the original message (same `messageId`) to its original exchange and routing key.

### Scenario H — Operations

```bash
curl -s http://localhost:8089/api/rabbitmq/queues -H "Authorization: Bearer $ADMIN" | jq .   # depth + consumers per queue
curl -s -X POST http://localhost:8089/api/rabbitmq/publish -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' \
  -d '{"exchange":"notifications.topic","routingKey":"notify.email.warning","payload":{"channel":"email","severity":"warning","recipient":"ops@example.com","text":"Disk 85%"}}'
```

---

## Part 4 — Endpoint reference

### Publish — any logged-in user

| Method & path | Input | Routed to |
|---|---|---|
| `POST /api/messages/orders` | `customerId` required ≤100 · `amountCents` > 0 · `currency` 3 upper-case letters | `orders.direct` / `order.created` → `orders.q` |
| `POST /api/messages/notifications` | `channel` `email\|sms\|push` · `severity` `info\|warning\|critical` · `recipient` ≤255 · `text` required ≤1000 | `notifications.topic` / `notify.<channel>.<severity>` |
| `POST /api/messages/broadcast` | `type` required ≤100 · `text` ≤1000 | `broadcast.fanout` → all bound queues |
| `POST /api/messages/reports` | `title` required ≤200 · `format` `pdf\|csv\|xlsx` · `department` ≤50 · `priority` `low\|normal\|high` | `reports.headers` by headers |
| `POST /api/messages/rpc/price` | `sku` required · `quantity` 1–100000 | `rpc.direct` / `price.quote`, waits for the reply |

Responses: `202` routed · `422` unroutable · `400` validation (`errors` lists fields) · `503` broker did not confirm ·
for RPC: `200` quote · `404` unknown SKU · `504` no reply.

### Operations — ADMIN

| Method & path | Input | Success | Errors |
|---|---|---|---|
| `GET /api/rabbitmq/queues` | — | `[ {queue, exists, messages, consumers} ]` | — |
| `GET /api/rabbitmq/log` | `queue`, `page`, `size` ≤100 | page `{messageId, queue, exchange, routingKey, type, status, attempt, error, receivedAt}` | — |
| `GET /api/rabbitmq/parking` | `status` `NEW\|REPLAYED\|DISCARDED`, `page`, `size` | page `{id, messageId, originalExchange, originalRoutingKey, originalQueue, reason, attempts, status, receivedAt, resolvedAt}` | — |
| `GET /api/rabbitmq/parking/{id}` | — | entry + `payload` | `404` |
| `POST /api/rabbitmq/parking/{id}/replay` | — | `202` | `404` · `409` already resolved or replay not routable |
| `POST /api/rabbitmq/parking/replay-all` | — | `202 {replayed}` | — |
| `POST /api/rabbitmq/parking/{id}/discard` | — | `200` | `404` · `409` already resolved |
| `POST /api/rabbitmq/publish` | `exchange`, `routingKey` (may be `""`), `payload` (JSON object) | `202` / `422` | `400` · `503` |

Log statuses: `PROCESSED` done · `DUPLICATE` same `messageId` already processed (skipped) · `RETRYING` failed, will
come back · `PARKED` moved to the parking lot.

---

## Part 5 — Routing reference

| Exchange (type) | Binding | Queue | Consumer does |
|---|---|---|---|
| `orders.direct` (direct) | `order.created` | `orders.q` | accept order; retries via `orders.retry.q` (5 s TTL) |
| `notifications.topic` (topic) | `notify.email.#` | `notifications.email.q` | send e-mail |
| | `notify.sms.#` | `notifications.sms.q` | send SMS |
| | `notify.*.critical` | `notifications.critical.q` | page on-call |
| `broadcast.fanout` (fanout) | — | `broadcast.cache.q`, `broadcast.search.q`, `broadcast.instance.<random>` | refresh caches/indexes |
| `reports.headers` (headers) | all: `format=pdf`, `priority=high` | `reports.urgent-pdf.q` | render urgent PDF |
| | any: `department=finance`, `format=csv` | `reports.finance.q` | finance report |
| `rpc.direct` (direct) | `price.quote` | `rpc.price.q` | reply with a quote |
| `parking.fanout` (fanout) | — | `parking-lot.q` | record in the parking lot |

Topic wildcards: `*` = exactly one word, `#` = zero or more words.

---

## Part 6 — Errors and FAQ

**I got 202 but the log shows nothing.** The consumer may still be working; also check you filter on the right queue
(a topic message can be in several). `GET /api/rabbitmq/queues` shows messages waiting.

**What does "DUPLICATE" mean?** The same `messageId` arrived again (e.g. a replay of something that had already
succeeded). It is acknowledged without repeating the work.

**Why was my message parked straight away?** Its content can never be processed (invalid JSON, missing fields, blocked
customer, amount ≤ 0). See `reason` in the parking-lot entry.

**What if RabbitMQ restarts?** Exchanges, queues and messages are durable/persistent; nothing acknowledged is lost
and unacknowledged messages are delivered again.

