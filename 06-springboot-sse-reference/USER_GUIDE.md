# User guide — 06 · Server-Sent Events (live streams)

Three live streams you can follow from a browser or a terminal: **metrics** (server health every 5 s), **notifications** (to everyone or to one person) and **audit** (who did what, admins only), plus history endpoints.

**Two ways to read this guide**

- **New to APIs?** Read [Part 1 — Basics](#part-1--basics-read-this-first-if-you-are-new-to-apis), then follow the step-by-step
  scenarios in Part 2. Copy each command into a terminal as you go.
- **Developer?** Jump to Part 3, the reference: every endpoint, every input rule, every response and error, with an
  example for each case.

## Contents

1. [Part 1 — Basics](#part-1--basics-read-this-first-if-you-are-new-to-apis)
2. [Part 2 — What a stream is](#part-2--what-a-stream-is)
3. [Part 3 — Scenarios](#part-3--scenarios)
4. [Part 4 — Endpoint reference](#part-4--endpoint-reference)
5. [Part 5 — Errors and FAQ](#part-5--errors-and-faq)

## Part 1 — Basics (read this first if you are new to APIs)

### 1.1 What you need

| Tool | Why | Get it |
|---|---|---|
| Docker Desktop | Starts the service and its database with one command | docker.com |
| A terminal | To run the examples. macOS/Linux: the built-in terminal. Windows: **Git Bash** or **WSL** (the examples use bash syntax; PowerShell's `curl` behaves differently) | built in / git-scm.com |
| `curl` | Sends HTTP requests; every example in this guide uses it | built in on macOS/Linux, included in Git Bash |
| `jq` (optional) | Pretty-prints JSON and extracts values such as the token | jqlang.github.io/jq |


Prefer clicking to typing? Open **Swagger UI** at http://localhost:8086/swagger-ui.html: every endpoint is listed with a
**Try it out** button. Click **Authorize** first and paste your token (see 1.3).
**Easiest of all**: open the live dashboard at http://localhost:8086, keep `admin` / `Admin@123!`, click **Connect All**, then **Start Simulation** — the chart, feed and audit table fill up in real time.

### 1.2 Start the service

From this project's folder:

```bash
docker compose -f docker/docker-compose.yml up --build
```

Wait until the log shows `Started ...Application`. Check it is alive:

```bash
curl http://localhost:8086/actuator/health
# {"status":"UP"}
```

Stop it with `Ctrl+C` (add `-d` to run it in the background, and `docker compose -f docker/docker-compose.yml down` to stop).

### 1.3 Log in and get a token

Almost every call needs a **token**: a long string that proves who you are. You get it by sending a username and
password once, then you attach it to every request in the `Authorization` header.

```bash
curl -s -X POST http://localhost:8086/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}'
```

Response `200`:

```json
{ "accessToken": "eyJhbGciOiJIUzI1NiJ9…", "tokenType": "Bearer", "expiresAt": "2026-12-21T18:45:00Z" }
```

Save it in a variable so the other examples can use it (one for a normal user, one for an admin):

```bash
TOKEN=$(curl -s -X POST http://localhost:8086/api/v1/auth/token -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}' | jq -r .accessToken)
ADMIN=$(curl -s -X POST http://localhost:8086/api/v1/auth/token -H 'Content-Type: application/json' \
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


## Part 2 — What a stream is

A normal request returns once. A **stream** request (`Accept: text/event-stream`) stays open and the server writes
events into it whenever something happens:

```
event: connected
data: {"subscriberId":"3c1…","channel":"notifications","user":"alice","lastEventId":41,"timestamp":"…"}

id: 42
event: notification
data: {"id":"…","level":"SUCCESS","message":"Deploy finished","from":"admin","to":"*","timestamp":"…"}

: keep-alive
```

- `event:` is the type, `data:` the JSON payload, `id:` a number that always increases.
- `: keep-alive` lines arrive every 15 s so proxies don't close an idle stream — ignore them.
- If the connection drops, a browser reconnects by itself and sends the last `id` it saw (`Last-Event-ID`); the server
  then **re-sends what you missed** (up to the last 200 events per stream).

---

## Part 3 — Scenarios

### Scenario A — Watch the dashboard (no code)

1. Open http://localhost:8086.
2. Sign in (top right). `admin` sees all three streams; `alice`/`bob` see metrics and notifications only.
3. **Connect All** (or click each stream badge). Dots turn green when connected.
4. Right panel → *Controls*: send a notification (to everyone or a single user) or an audit event.
5. *Info* shows connection states, *Frames* shows every raw event with its id.

### Scenario B — Follow notifications in a terminal

```bash
curl -N http://localhost:8086/api/v1/sse/notifications -H "Authorization: Bearer $TOKEN"
```

`-N` stops curl from buffering. Leave it running and, in a second terminal:

```bash
# to everyone
curl -s -X POST http://localhost:8086/admin/notifications -H "Authorization: Bearer $ADMIN" \
  -H 'Content-Type: application/json' -d '{"message":"Deploy finished","level":"SUCCESS"}'
# only to alice (bob's stream does not receive it)
curl -s -X POST http://localhost:8086/admin/notifications -H "Authorization: Bearer $ADMIN" \
  -H 'Content-Type: application/json' -d '{"message":"Your report is ready","level":"INFO","username":"alice"}'
```

The response tells you the event id and how many open streams received it: `{"eventId":43,"deliveredTo":1,…}`.

### Scenario C — Resume after a disconnect

```bash
# Stop the first curl with Ctrl+C after you saw "id: 43". Send two more notifications. Then:
curl -N http://localhost:8086/api/v1/sse/notifications -H "Authorization: Bearer $TOKEN" -H 'Last-Event-ID: 43'
# → the two notifications arrive immediately, then new ones as they happen
# (their ids may skip numbers: all three streams share one counter)
```

(Clients that cannot set headers can use `?lastEventId=43` instead.)

### Scenario D — Live audit trail for security staff

```bash
curl -N http://localhost:8086/api/v1/sse/audit -H "Authorization: Bearer $ADMIN"
# in another terminal, record an event (the actor is whoever calls):
curl -s -X POST http://localhost:8086/admin/audit -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' \
  -d '{"action":"DELETE","resourceType":"user","resourceId":"42","details":{"reason":"GDPR request"}}'
# later, search the stored log:
curl -s 'http://localhost:8086/api/v1/audit?action=DELETE&from=2026-12-01T00:00:00Z' -H "Authorization: Bearer $ADMIN" | jq .
```

Sending a notification is itself audited (`NOTIFICATION_SENT`).

### Scenario E — Use it from a web page

```html
<script>
// EventSource cannot send headers, so the token goes in the URL (short-lived tokens only)
const es = new EventSource('http://localhost:8086/api/v1/sse/metrics?access_token=' + token);
es.addEventListener('metrics', e => {
  const m = JSON.parse(e.data);
  console.log(`heap ${m.heapUsedMb}/${m.heapMaxMb} MB, cpu ${m.processCpuPercent}%`);
});
es.onerror = () => { if (es.readyState === EventSource.CLOSED) console.log('refused: token or role'); };
</script>
```

### Scenario F — Charts and history without a stream

```bash
curl -s http://localhost:8086/api/v1/metrics/current -H "Authorization: Bearer $TOKEN" | jq .
curl -s 'http://localhost:8086/api/v1/metrics/history?name=heapUsedMb&minutes=60' -H "Authorization: Bearer $TOKEN" | jq .
```

### Scenario G — See and close open connections (admin)

```bash
curl -s http://localhost:8086/admin/streams -H "Authorization: Bearer $ADMIN" | jq .
curl -s http://localhost:8086/admin/streams/subscribers -H "Authorization: Bearer $ADMIN" | jq .
curl -s -X DELETE http://localhost:8086/admin/streams/subscribers/<id> -H "Authorization: Bearer $ADMIN"
```

---

## Part 4 — Endpoint reference

### Streams (`Accept: text/event-stream`)

Token: `Authorization: Bearer …` header **or** `?access_token=…`. Resume: `Last-Event-ID` header or `?lastEventId=`.

| Stream | Who | Events | Stays open |
|---|---|---|---|
| `GET /api/v1/sse/metrics` | USER | `metrics` every 5 s: `heapUsedMb, heapMaxMb, nonHeapUsedMb, processCpuPercent, systemLoadAverage, availableProcessors, threads, uptimeSeconds, sseConnections, timestamp` | 1 h |
| `GET /api/v1/sse/notifications` | USER | `notification`: `id, level, message, from, to ("*" or a username), timestamp` | 30 min |
| `GET /api/v1/sse/audit` | ADMIN | `audit`: `id, actor, action, resourceType, resourceId, resource, details, timestamp` | 8 h |

All streams start with `event: connected`. When a stream times out the browser reconnects automatically (and resumes).

| Status | When |
|---|---|
| `200` | Stream open |
| `401` | No/invalid token |
| `403` | `audit` without ADMIN |
| `429` (+ `Retry-After: 30`) | You already have 6 open streams |

### History and current values

| Endpoint | Who | Parameters | Response | Errors |
|---|---|---|---|---|
| `GET /api/v1/metrics/current` | USER | — | one metrics sample | — |
| `GET /api/v1/metrics/history` | USER | `name` required: `heapUsedMb`, `processCpuPercent`, `threads`, `sseConnections`; `minutes` 1–1440 (default 60) | `[ {timestamp, value} ]`, one sample per 30 s, kept 24 h | `400` unknown name / minutes out of range |
| `GET /api/v1/audit` | ADMIN | `actor`, `action`, `from`, `to` (ISO times), `page` (≥0), `size` (1–100, default 20) | page, newest first | `400` · `403` |

### Admin actions

| Endpoint | Body | Response | Errors |
|---|---|---|---|
| `POST /admin/notifications` | `message` required ≤1000 · `level` `INFO\|SUCCESS\|WARN\|ERROR` (default INFO) · `username` optional (blank = everyone) | `202 {id, level, message, from, to, timestamp, eventId, deliveredTo}` | `400` · `403` |
| `POST /admin/audit` | `action` required, upper case `A-Z _` 2–100 chars · `resourceType` ≤100 · `resourceId` ≤255 · `details` any JSON object | `201` stored event | `400` · `403` |
| `GET /admin/streams` | — | `{total, perChannel, perUser, lastEventId}` | `403` |
| `GET /admin/streams/subscribers` | — | `[ {id, channel, user, connectedAt} ]` | `403` |
| `DELETE /admin/streams/subscribers/{id}` | — | `204` (the client will usually reconnect) | `404` unknown id |

---

## Part 5 — Errors and FAQ

**curl shows nothing until I press Ctrl+C.** Add `-N` (no buffering). Behind nginx, the proxy needs `proxy_buffering off`.

**The browser keeps reconnecting with errors.** `EventSource` retries on network errors, but if the server answers
401/403/429 it stops (state `CLOSED`): check the token (15 min lifetime), the role (audit = ADMIN) and the number of
open tabs (max 6 streams per user).

**I missed events during a long outage.** Only the last 200 events per stream are kept in memory. Use
`/api/v1/audit` and `/api/v1/metrics/history` to fill the gap.

**Can I receive only my own notifications?** You always receive broadcasts plus notifications addressed to you;
messages addressed to someone else never reach your stream, not even on replay.

