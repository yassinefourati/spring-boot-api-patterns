# User guide — 07 · Webhooks

This service does two jobs. **Outgoing**: other systems register a URL and receive a signed HTTP POST whenever an event happens (with automatic retries). **Incoming**: it receives webhooks from GitHub, Stripe and partners, checks they are genuine, and stores them exactly once.

**Two ways to read this guide**

- **New to APIs?** Read [Part 1 — Basics](#part-1--basics-read-this-first-if-you-are-new-to-apis), then follow the step-by-step
  scenarios in Part 2. Copy each command into a terminal as you go.
- **Developer?** Jump to Part 3, the reference: every endpoint, every input rule, every response and error, with an
  example for each case.

## Contents

1. [Part 1 — Basics](#part-1--basics-read-this-first-if-you-are-new-to-apis)
2. [Part 2 — Key ideas](#part-2--key-ideas)
3. [Part 3 — Scenarios: sending webhooks](#part-3--scenarios-sending-webhooks)
4. [Part 4 — Scenarios: receiving webhooks](#part-4--scenarios-receiving-webhooks)
5. [Part 5 — Endpoint reference](#part-5--endpoint-reference)
6. [Part 6 — Errors and FAQ](#part-6--errors-and-faq)

## Part 1 — Basics (read this first if you are new to APIs)

### 1.1 What you need

| Tool | Why | Get it |
|---|---|---|
| Docker Desktop | Starts the service and its database with one command | docker.com |
| A terminal | To run the examples. macOS/Linux: the built-in terminal. Windows: **Git Bash** or **WSL** (the examples use bash syntax; PowerShell's `curl` behaves differently) | built in / git-scm.com |
| `curl` | Sends HTTP requests; every example in this guide uses it | built in on macOS/Linux, included in Git Bash |
| `jq` (optional) | Pretty-prints JSON and extracts values such as the token | jqlang.github.io/jq |
| A public test receiver (optional) | See the webhooks you send arrive | https://webhook.site gives you a free URL |

Prefer clicking to typing? Open **Swagger UI** at http://localhost:8087/swagger-ui.html: every endpoint is listed with a
**Try it out** button. Click **Authorize** first and paste your token (see 1.3).


### 1.2 Start the service

From this project's folder:

```bash
docker compose -f docker/docker-compose.yml up --build
```

Wait until the log shows `Started ...Application`. Check it is alive:

```bash
curl http://localhost:8087/actuator/health
# {"status":"UP"}
```

Stop it with `Ctrl+C` (add `-d` to run it in the background, and `docker compose -f docker/docker-compose.yml down` to stop).

### 1.3 Log in and get a token

Almost every call needs a **token**: a long string that proves who you are. You get it by sending a username and
password once, then you attach it to every request in the `Authorization` header.

```bash
curl -s -X POST http://localhost:8087/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}'
```

Response `200`:

```json
{ "accessToken": "eyJhbGciOiJIUzI1NiJ9…", "tokenType": "Bearer", "expiresAt": "2026-12-21T18:45:00Z" }
```

Save it in a variable so the other examples can use it (one for a normal user, one for an admin):

```bash
TOKEN=$(curl -s -X POST http://localhost:8087/api/v1/auth/token -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}' | jq -r .accessToken)
ADMIN=$(curl -s -X POST http://localhost:8087/api/v1/auth/token -H 'Content-Type: application/json' \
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
| **Endpoint** | A URL that wants to receive events, with the list of event types it cares about (`order.completed`, … or `*` for all) |
| **Event** | Something that happened: a `type` (lower-case words separated by dots, e.g. `invoice.paid`) and a JSON `data` object |
| **Delivery** | One attempt-history of sending one event to one endpoint: `PENDING → SUCCEEDED`, or after the last failed attempt `DEAD` |
| **Dead-letter queue (DLQ)** | Where `DEAD` deliveries wait for a human to retry or discard them |
| **Secret** | Random key (`whsec_…`) shared with the endpoint owner, used to sign each request so the receiver can trust it |

All management endpoints (`/api/webhooks/**`) need the **admin** token. The receivers (`/webhooks/incoming/**`) need
no token — they are protected by signatures instead.

---

## Part 3 — Scenarios: sending webhooks

### Scenario A — Register a receiver and send it an event

```bash
# 1. Get a test URL from https://webhook.site and register it
EP=$(curl -s -X POST http://localhost:8087/api/webhooks/endpoints -H "Authorization: Bearer $ADMIN" \
  -H 'Content-Type: application/json' \
  -d '{"name":"Order system","url":"https://webhook.site/<your-id>","events":["order.completed","order.cancelled"],"description":"ERP sync"}')
echo "$EP" | jq .
```

```json
{ "id": "1d2c…", "name": "Order system", "url": "https://webhook.site/<your-id>",
  "events": ["order.completed", "order.cancelled"], "active": true, "description": "ERP sync",
  "secretHint": "whsec_3fA9…", "createdAt": "…", "updatedAt": "…",
  "secret": "whsec_3fA9xY…full value…" }
```

**Copy `secret` now** — it is never shown again (only `secretHint`). Give it to the receiver's owner.

```bash
# 2. Send a test ping
curl -s -X POST http://localhost:8087/api/webhooks/endpoints/$(echo "$EP" | jq -r .id)/test -H "Authorization: Bearer $ADMIN"

# 3. Publish a real event
curl -s -X POST http://localhost:8087/api/webhooks/events -H "Authorization: Bearer $ADMIN" \
  -H 'Content-Type: application/json' -d '{"type":"order.completed","data":{"orderId":"o-1001","total":42.50}}'
# → 202 {"eventId":"9a7b…","type":"order.completed","deliveries":1}
```

What the receiver gets:

```
POST /<your-id>
Content-Type: application/json
X-Webhook-Id: 7f3e…            (this delivery)
X-Webhook-Event-Id: 9a7b…      (the event; the same on every retry — use it to ignore duplicates)
X-Webhook-Event: order.completed
X-Webhook-Attempt: 1
X-Webhook-Timestamp: 1766341800
X-Webhook-Signature: sha256=5d41402abc4b2a76…

{"id":"9a7b…","type":"order.completed","apiVersion":"2024-01-01","createdAt":"…","data":{"orderId":"o-1001","total":42.50}}
```

### Scenario B — Check that it arrived

```bash
curl -s "http://localhost:8087/api/webhooks/deliveries?eventId=9a7b…" -H "Authorization: Bearer $ADMIN" | jq .
# status SUCCEEDED, attempts 1, lastResponseStatus 200, durationMs …
curl -s http://localhost:8087/api/webhooks/deliveries/stats -H "Authorization: Bearer $ADMIN"
# {"DEAD":0,"DLQ":0,"IN_PROGRESS":0,"PENDING":0,"SUCCEEDED":3}
```

### Scenario C — The receiver is down

If the receiver answers 5xx, 408, 429 or does not answer, the delivery is retried after ~10 s, ~30 s, ~90 s, ~4.5 min,
~13.5 min … (capped at 1 h, with a little randomness; a `Retry-After` header from the receiver is respected). After
6 attempts it becomes `DEAD` and goes to the DLQ. Once the receiver works again:

```bash
curl -s http://localhost:8087/api/webhooks/dlq -H "Authorization: Bearer $ADMIN" | jq .
curl -s -X POST http://localhost:8087/api/webhooks/dlq/<dlq-id>/retry -H "Authorization: Bearer $ADMIN"      # one
curl -s -X POST "http://localhost:8087/api/webhooks/dlq/retry-all?endpointId=<endpoint-id>" -H "Authorization: Bearer $ADMIN"   # all for that endpoint
curl -s -X DELETE http://localhost:8087/api/webhooks/dlq/<dlq-id> -H "Authorization: Bearer $ADMIN"          # give up on one
```

Answers like 400, 401, 404 are treated as **permanent** (retrying would not help) → `DEAD` immediately.
A **410 Gone** additionally **deactivates** the endpoint ("I don't want webhooks anymore").

### Scenario D — Maintain endpoints

```bash
ID=<endpoint-id>
curl -s -X PATCH http://localhost:8087/api/webhooks/endpoints/$ID -H "Authorization: Bearer $ADMIN" \
  -H 'Content-Type: application/json' -d '{"active":false}'                         # pause (events are not queued for it)
curl -s -X PATCH http://localhost:8087/api/webhooks/endpoints/$ID -H "Authorization: Bearer $ADMIN" \
  -H 'Content-Type: application/json' -d '{"active":true,"events":["*"]}'          # resume, subscribe to everything
curl -s -X POST http://localhost:8087/api/webhooks/endpoints/$ID/rotate-secret -H "Authorization: Bearer $ADMIN"   # leaked secret
curl -s -X POST http://localhost:8087/api/webhooks/deliveries/<delivery-id>/redeliver -H "Authorization: Bearer $ADMIN"
curl -s -X DELETE http://localhost:8087/api/webhooks/endpoints/$ID -H "Authorization: Bearer $ADMIN"
```

### Scenario E — Verify our signature (receiver side)

Python:

```python
import hmac, hashlib, time
def verify(raw_body: bytes, headers, secret: str) -> bool:
    ts = headers["X-Webhook-Timestamp"]
    if abs(time.time() - int(ts)) > 300:          # reject replays older than 5 minutes
        return False
    expected = "sha256=" + hmac.new(secret.encode(), f"{ts}.".encode() + raw_body, hashlib.sha256).hexdigest()
    return hmac.compare_digest(expected, headers["X-Webhook-Signature"])
```

Node.js:

```js
const crypto = require('crypto');
function verify(rawBody, h, secret) {
  const ts = h['x-webhook-timestamp'];
  if (Math.abs(Date.now() / 1000 - Number(ts)) > 300) return false;
  const expected = 'sha256=' + crypto.createHmac('sha256', secret).update(`${ts}.${rawBody}`).digest('hex');
  return crypto.timingSafeEqual(Buffer.from(expected), Buffer.from(h['x-webhook-signature']));
}
```

Always sign-check the **raw** body bytes (before any JSON parsing) and answer `2xx` quickly; do slow work afterwards.

---

## Part 4 — Scenarios: receiving webhooks

### Scenario F — GitHub

In your repository → *Settings → Webhooks*: Payload URL `https://<your-host>/webhooks/incoming/github`, content type
`application/json`, secret = the value of `GITHUB_WEBHOOK_SECRET`. To simulate locally:

```bash
BODY='{"ref":"refs/heads/main","repository":{"full_name":"acme/app"},"commits":[{},{}]}'
SIG="sha256=$(printf '%s' "$BODY" | openssl dgst -sha256 -hmac 'changeme-github-secret' | sed 's/^.* //')"
curl -s -X POST http://localhost:8087/webhooks/incoming/github -H 'Content-Type: application/json' \
  -H 'X-GitHub-Event: push' -H "X-GitHub-Delivery: $(uuidgen)" -H "X-Hub-Signature-256: $SIG" -d "$BODY"
# → 202 {"id":"…","status":"accepted","processed":true}
```

A `push` also publishes our own outgoing event `repository.pushed`; `pull_request` publishes `repository.pull_request`.
Send the same request again (same `X-GitHub-Delivery`) → `200 {"status":"duplicate"}` — stored once, processed once.

### Scenario G — Stripe

Dashboard → *Developers → Webhooks*: endpoint `https://<your-host>/webhooks/incoming/stripe`, signing secret →
`STRIPE_WEBHOOK_SECRET`. To simulate:

```bash
BODY='{"id":"evt_123","type":"payment_intent.succeeded","data":{"object":{"id":"pi_1","amount":4250,"currency":"eur"}}}'
TS=$(date +%s)
SIG=$(printf '%s' "$TS.$BODY" | openssl dgst -sha256 -hmac 'changeme-stripe-secret' | sed 's/^.* //')
curl -s -X POST http://localhost:8087/webhooks/incoming/stripe -H 'Content-Type: application/json' \
  -H "Stripe-Signature: t=$TS,v1=$SIG" -d "$BODY"
```

`payment_intent.succeeded` → outgoing `payment.processed`; `charge.refunded` → `payment.refunded`. Signatures older
than 5 minutes are rejected (replay protection).

### Scenario H — A partner system (generic receiver)

Each partner gets a name and a secret in configuration (`app.webhooks.incoming.sources`, e.g. `partner-a`). The partner
signs exactly like we do (Scenario E) and sends:

```bash
BODY='{"shipmentId":"s-77","status":"delivered"}'; TS=$(date +%s)
SIG="sha256=$(printf '%s' "$TS.$BODY" | openssl dgst -sha256 -hmac 'changeme-partner-a' | sed 's/^.* //')"
curl -s -X POST http://localhost:8087/webhooks/incoming/partner-a -H 'Content-Type: application/json' \
  -H 'X-Webhook-Id: evt-0001' -H 'X-Webhook-Event: shipment.delivered' \
  -H "X-Webhook-Timestamp: $TS" -H "X-Webhook-Signature: $SIG" -d "$BODY"
```

### Scenario I — Inspect and re-run received events

```bash
curl -s 'http://localhost:8087/api/webhooks/incoming-events?source=github' -H "Authorization: Bearer $ADMIN" | jq .
curl -s http://localhost:8087/api/webhooks/incoming-events/<id> -H "Authorization: Bearer $ADMIN" | jq .   # with payload
curl -s -X POST http://localhost:8087/api/webhooks/incoming-events/<id>/reprocess -H "Authorization: Bearer $ADMIN"
```

Re-processing is for events whose processing failed (`processed:false`, `error` set); processed events answer `409`.

---

## Part 5 — Endpoint reference

### Endpoints (subscribers) — ADMIN

| Method & path | Input | Success | Errors |
|---|---|---|---|
| `POST /api/webhooks/endpoints` | `name` (≤255), `url` (http/https, ≤2048, public address), `events` (non-empty list of `a.b` types or `*`), `description` (≤1000) | `201` + `Location`, body includes `secret` once | `400` invalid URL, private/reserved address, bad event type, missing fields |
| `GET /api/webhooks/endpoints` | — | `200` list (secret masked) | — |
| `GET /api/webhooks/endpoints/{id}` | — | `200` | `404` |
| `PATCH /api/webhooks/endpoints/{id}` | any of `name`, `url`, `events`, `description`, `active` | `200` | `400` · `404` · `409` changed concurrently |
| `POST /api/webhooks/endpoints/{id}/rotate-secret` | — | `200` with the new `secret` (old one stops working) | `404` |
| `POST /api/webhooks/endpoints/{id}/test` | — | `202 {eventId, type:"webhook.ping", deliveries:1}` (sent even if the endpoint is paused; 1 attempt) | `404` |
| `DELETE /api/webhooks/endpoints/{id}` | — | `204` (its deliveries and DLQ entries are removed) | `404` |

URLs that are refused: anything not http/https, URLs with `user:password@`, hosts that resolve to loopback,
private networks (10.x, 172.16–31.x, 192.168.x), link-local, carrier-grade NAT (100.64/10), IPv6 local ranges, and
cloud metadata addresses (169.254.169.254, metadata.google.internal).

### Events and deliveries — ADMIN

| Method & path | Input | Success | Errors |
|---|---|---|---|
| `POST /api/webhooks/events` | `type` (required, lower-case dotted), `data` (JSON object, optional) | `202 {eventId, type, deliveries}` (0 when no active endpoint subscribes) | `400` bad type |
| `GET /api/webhooks/deliveries` | `endpointId`, `eventId`, `status` (`PENDING`, `IN_PROGRESS`, `SUCCEEDED`, `DEAD`), `page`, `size` ≤100 | `200` page, newest first | `400` |
| `GET /api/webhooks/deliveries/stats` | — | `200` counts per status + `DLQ` | — |
| `GET /api/webhooks/deliveries/{id}` | — | `200` incl. `payload`, `lastResponseStatus`, `lastError`, `durationMs` | `404` |
| `POST /api/webhooks/deliveries/{id}/redeliver` | — | `202` new delivery for the same event id | `404` |
| `GET /api/webhooks/dlq` | `endpointId`, `page`, `size` | `200` page `{id, deliveryId, endpointId, eventType, failureReason, attempts, failedAt}` | — |
| `POST /api/webhooks/dlq/{id}/retry` | — | `202` new delivery | `404` · `409` endpoint inactive (activate it first) |
| `POST /api/webhooks/dlq/retry-all` | `endpointId` optional | `202 {requeued}` | `409` an endpoint is inactive |
| `DELETE /api/webhooks/dlq/{id}` | — | `204` | `404` |

### Receivers — public, signature-checked

| Path | Required headers | Event id / type taken from |
|---|---|---|
| `POST /webhooks/incoming/github` | `X-Hub-Signature-256: sha256=<HMAC(secret, body)>`, `X-GitHub-Event`, `X-GitHub-Delivery` | `X-GitHub-Delivery` / `X-GitHub-Event` |
| `POST /webhooks/incoming/stripe` | `Stripe-Signature: t=<unix>,v1=<HMAC(secret, t.body)>` (several `v1` allowed) | body `id` / `type` |
| `POST /webhooks/incoming/{source}` | `X-Webhook-Signature: sha256=<HMAC(secret, ts.body)>`, `X-Webhook-Timestamp`, `X-Webhook-Id`, `X-Webhook-Event` | headers |

| Status | When |
|---|---|
| `202 {id, status:"accepted", processed}` | New event stored (`processed:false` + `processingError` if our handler failed — it can be re-run) |
| `200 {status:"duplicate"}` | Already received (same provider id) |
| `400` | Empty body, not JSON, missing id/type headers or fields |
| `401` | Signature missing, wrong, or timestamp older than 5 minutes |
| `404` | Unknown `{source}` |
| `413` | Body over 1 MB |

### Incoming events — ADMIN

| Method & path | Input | Success | Errors |
|---|---|---|---|
| `GET /api/webhooks/incoming-events` | `source`, `page`, `size` | `200` page `{id, source, externalId, eventType, processed, attempts, error, receivedAt, processedAt}` | — |
| `GET /api/webhooks/incoming-events/{id}` | — | `200` incl. `payload` | `404` |
| `POST /api/webhooks/incoming-events/{id}/reprocess` | — | `200 {id, duplicate:false, processed, error}` | `404` · `409` already processed |

---

## Part 6 — Errors and FAQ

**Registration says "resolves to a private or reserved address".** Webhooks can only target public hosts (this stops
the service from being used to reach internal systems). For a local test receiver set
`WEBHOOK_ALLOW_PRIVATE_TARGETS=true` — never in production.

**My receiver got the same event twice.** Delivery is *at least once*: a timeout after your server processed the
request causes a retry. Store `X-Webhook-Event-Id` and ignore repeats.

**Deliveries stay PENDING.** They wait for `nextRetryAt` (see `GET /api/webhooks/deliveries/{id}`). Nothing is lost if
the service restarts.

**GitHub/Stripe test calls get 401.** The secret in GitHub/Stripe must match `GITHUB_WEBHOOK_SECRET` /
`STRIPE_WEBHOOK_SECRET`, and nothing between them and us may modify the body (some proxies re-encode JSON).

**Why do provider events also trigger my outgoing endpoints?** Some provider events are translated into our own events
(`repository.pushed`, `payment.processed`, `payment.refunded`). Subscribe to those types to be notified.

