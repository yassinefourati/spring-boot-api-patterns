# User guide — 05 · WebSocket Chat (STOMP)

A real-time chat: rooms, private messages, who-is-online, announcements and an activity feed. Use it from the built-in web page, from code over WebSocket (STOMP), or read history through REST.

**Two ways to read this guide**

- **New to APIs?** Read [Part 1 — Basics](#part-1--basics-read-this-first-if-you-are-new-to-apis), then follow the step-by-step
  scenarios in Part 2. Copy each command into a terminal as you go.
- **Developer?** Jump to Part 3, the reference: every endpoint, every input rule, every response and error, with an
  example for each case.

## Contents

1. [Part 1 — Basics](#part-1--basics-read-this-first-if-you-are-new-to-apis)
2. [Part 2 — Using the web page](#part-2--using-the-web-page)
3. [Part 3 — Scenarios from code](#part-3--scenarios-from-code)
4. [Part 4 — STOMP reference](#part-4--stomp-reference)
5. [Part 5 — REST reference](#part-5--rest-reference)
6. [Part 6 — Errors and FAQ](#part-6--errors-and-faq)

## Part 1 — Basics (read this first if you are new to APIs)

### 1.1 What you need

| Tool | Why | Get it |
|---|---|---|
| Docker Desktop | Starts the service and its database with one command | docker.com |
| A terminal | To run the examples. macOS/Linux: the built-in terminal. Windows: **Git Bash** or **WSL** (the examples use bash syntax; PowerShell's `curl` behaves differently) | built in / git-scm.com |
| `curl` | Sends HTTP requests; every example in this guide uses it | built in on macOS/Linux, included in Git Bash |
| `jq` (optional) | Pretty-prints JSON and extracts values such as the token | jqlang.github.io/jq |


Prefer clicking to typing? Open **Swagger UI** at http://localhost:8085/swagger-ui.html: every endpoint is listed with a
**Try it out** button. Click **Authorize** first and paste your token (see 1.3).
**Easiest of all**: open http://localhost:8085 in two browser windows, sign in as `alice` in one and `bob` in the other, and chat. Everything in this guide can be tried from that page.

### 1.2 Start the service

From this project's folder:

```bash
docker compose -f docker/docker-compose.yml up --build
```

Wait until the log shows `Started ...Application`. Check it is alive:

```bash
curl http://localhost:8085/actuator/health
# {"status":"UP"}
```

Stop it with `Ctrl+C` (add `-d` to run it in the background, and `docker compose -f docker/docker-compose.yml down` to stop).

### 1.3 Log in and get a token

Almost every call needs a **token**: a long string that proves who you are. You get it by sending a username and
password once, then you attach it to every request in the `Authorization` header.

```bash
curl -s -X POST http://localhost:8085/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}'
```

Response `200`:

```json
{ "accessToken": "eyJhbGciOiJIUzI1NiJ9…", "tokenType": "Bearer", "expiresAt": "2026-12-21T18:45:00Z" }
```

Save it in a variable so the other examples can use it (one for a normal user, one for an admin):

```bash
TOKEN=$(curl -s -X POST http://localhost:8085/api/v1/auth/token -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}' | jq -r .accessToken)
ADMIN=$(curl -s -X POST http://localhost:8085/api/v1/auth/token -H 'Content-Type: application/json' \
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


## Part 2 — Using the web page

1. Open http://localhost:8085. Enter a username and password (pre-filled with alice) and click **Connect**.
2. The left column lists rooms (`#general`, `#engineering`, `#random`) with unread counters, and the people online.
3. Type in the box and press **Enter** to post to the current room (**Shift+Enter** for a new line). The last 50
   messages of a room load when you open it.
4. **Private DM** tab: type a username (or click a person in the online list) and send. You see the conversation history.
5. **Announcements** tab: server-wide messages from admins.
6. Right panel: **Notifications** (activity feed, DMs, errors), **Frame Log** (every message sent/received — handy to
   learn the protocol), **Server Push** (admin tools: announce, notify one user, force-disconnect a user).
7. The bottom bar shows frames sent/received and the round-trip latency.

Things to try: open a second window as `bob` and watch alice appear online; send a DM; as `admin` send an
announcement; as `admin` disconnect `bob` and see his window drop the connection.

---

## Part 3 — Scenarios from code

The chat uses **STOMP over WebSocket** with a SockJS fallback. The flow is always: get a token → connect with the
token → subscribe to what you want to receive → send.

### Scenario A — Minimal Node.js client

```bash
npm install @stomp/stompjs ws
```

```js
// chat.mjs — node chat.mjs alice Alice@123!
import { Client } from '@stomp/stompjs';
import WebSocket from 'ws';
const [user, pass] = process.argv.slice(2);
const { accessToken } = await (await fetch('http://localhost:8085/api/v1/auth/token', {
  method: 'POST', headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ username: user, password: pass }) })).json();

const client = new Client({
  webSocketFactory: () => new WebSocket('ws://localhost:8085/ws/websocket'),   // raw WebSocket under the SockJS endpoint
  connectHeaders: { Authorization: 'Bearer ' + accessToken },
  onConnect: () => {
    client.subscribe('/topic/chat/general', m => console.log('room', JSON.parse(m.body)));
    client.subscribe('/user/queue/private', m => console.log('dm', JSON.parse(m.body)));
    client.subscribe('/user/queue/errors', m => console.warn('error', JSON.parse(m.body)));
    client.publish({ destination: '/app/rooms/general/join', body: '{}' });
    client.publish({ destination: '/app/chat/general', body: JSON.stringify({ content: 'Hello from Node' }) });
  },
  onStompError: f => console.error('refused:', f.headers.message),
});
client.activate();
```

A room message as received:

```json
{ "id": "5b1e…", "type": "TEXT", "room": "general", "sender": "alice", "recipient": null,
  "content": "Hello from Node", "timestamp": "2026-12-21T18:30:00Z" }
```

### Scenario B — Private message

Send `{"content":"psst"}` to `/app/private/bob`. Bob receives it on `/user/queue/private`; your other tabs receive a
copy too, so conversations stay in sync. `type` is `PRIVATE` and `recipient` is `bob`.

### Scenario C — Know who is in a room

Subscribe to `/topic/presence/general` before sending `/app/rooms/general/join`. You get
`{"event":"USER_JOINED","username":"bob","room":"general","timestamp":…}` and later `USER_LEFT` (also sent
automatically when the connection drops). `/topic/presence` gives `ONLINE`/`OFFLINE` for the whole server.

### Scenario D — Post from another system (no WebSocket)

A build server can post into a room over plain HTTP; connected users see it live:

```bash
curl -s -X POST http://localhost:8085/api/v1/rooms/engineering/messages -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"content":"Build #512 passed"}'
```

### Scenario E — Load history (scroll back)

```bash
curl -s 'http://localhost:8085/api/v1/rooms/general/messages?limit=50' -H "Authorization: Bearer $TOKEN" | jq .
# take the timestamp of the FIRST (oldest) message and ask for what came before it:
curl -s 'http://localhost:8085/api/v1/rooms/general/messages?limit=50&before=2026-12-21T18:00:00Z' -H "Authorization: Bearer $TOKEN" | jq .
```

### Scenario F — Admin tasks

```bash
curl -s -X POST http://localhost:8085/api/v1/rooms -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' \
  -d '{"slug":"support","name":"Customer Support","description":"Ticket chatter"}'
curl -s -X POST http://localhost:8085/api/admin/announcements -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' \
  -d '{"message":"Maintenance at 18:00 UTC"}'
curl -s -X POST http://localhost:8085/api/admin/notifications -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' \
  -d '{"username":"bob","message":"Your export is ready","level":"SUCCESS"}'
curl -s -X POST http://localhost:8085/api/admin/users/bob/disconnect -H "Authorization: Bearer $ADMIN"
curl -s -X DELETE http://localhost:8085/api/v1/rooms/support -H "Authorization: Bearer $ADMIN"
```

---

## Part 4 — STOMP reference

**Connect**: `ws://localhost:8085/ws/websocket` (raw WebSocket) or `http://localhost:8085/ws` (SockJS, browsers).
The `CONNECT` frame must include the header `Authorization: Bearer <token>`. Heart-beats: 10 s both ways.

| Problem on connect | Result |
|---|---|
| No `Authorization` header | `ERROR` frame "CONNECT requires an 'Authorization: Bearer <token>' header", connection closed |
| Invalid / expired token | `ERROR` frame "Invalid or expired token", connection closed |
| Page served from an origin not in `WS_ALLOWED_ORIGINS` | Handshake refused (403) |
| Nothing sent within 30 s of opening the socket | Socket closed |

### Send (client → server)

| Destination | Body | Effect | Possible errors (on `/user/queue/errors`) |
|---|---|---|---|
| `/app/chat/{room}` | `{"content": "…"}` 1–2000 chars | Stored, then broadcast on `/topic/chat/{room}` | `400 VALIDATION_FAILED` empty/too long · `400 BAD_REQUEST` not JSON · `404 NOT_FOUND` unknown room |
| `/app/private/{username}` | `{"content": "…"}` | Stored, delivered to both users' `/user/queue/private` | `404` unknown user · `400` sending to yourself |
| `/app/rooms/{room}/join` | `{}` | You are listed in the room; `USER_JOINED` broadcast once per user | `404` unknown room |
| `/app/rooms/{room}/leave` | `{}` | `USER_LEFT` when your last tab leaves | — |
| `/app/ping` | `{"clientTs": <ms>}` | Reply on `/user/queue/pong`: `{pong, clientTs, serverTs}` | — |

Frames are handled in parallel, so frames sent at the same instant may take effect in a different order. When one
depends on another (e.g. `join`, then `leave`), wait for the first one's event before sending the next.

The sender is always taken from your token — a `sender` field in the body is ignored.
Rate limit: **20 frames per 10 seconds** per user. Over it, the frame is dropped and you get
`{"status":429,"code":"RATE_LIMITED",…}` on `/user/queue/errors`; the connection stays open.
Sending to any destination not starting with `/app/` → `ERROR` frame, connection closed.

### Subscribe (server → client)

| Destination | Receives |
|---|---|
| `/topic/chat/{room}` | Room messages `{id, type:"TEXT", room, sender, content, timestamp}` |
| `/topic/presence/{room}` | `{event: USER_JOINED \| USER_LEFT, username, room, timestamp}` |
| `/topic/presence` | `{event: ONLINE \| OFFLINE, username, timestamp}` |
| `/topic/announcements` | `{id, type:"ANNOUNCEMENT", sender, content, timestamp}` |
| `/topic/activity` | `{event, text, timestamp}` — joins/leaves, online/offline, rooms created/deleted, announcements |
| `/user/queue/private` | DMs to and from you `{id, type:"PRIVATE", sender, recipient, content, timestamp}` |
| `/user/queue/notifications` | `{event:"NOTIFICATION", level, message, from, timestamp}` |
| `/user/queue/errors` | `{status, code, detail, destination, timestamp}` for frames you sent |
| `/user/queue/pong` | Ping replies |

Subscribing to anything else → `ERROR` frame "Subscription not allowed", connection closed.

---

## Part 5 — REST reference

All need a token. Messages use the same JSON shape as STOMP.

| Method & path | Who | Input | Success | Errors |
|---|---|---|---|---|
| `GET /api/v1/rooms` | USER | — | `200 [ {slug, name, description, createdBy, createdAt, online} ]` | `401` |
| `GET /api/v1/rooms/{slug}` | USER | — | `200` room | `404` |
| `GET /api/v1/rooms/{slug}/messages` | USER | `limit` 1–100 (default 50), `before` ISO time (optional) | `200` messages oldest → newest | `400` bad limit/time · `404` room |
| `POST /api/v1/rooms/{slug}/messages` | USER | `{"content"}` 1–2000 | `201` message (also broadcast live) | `400` · `404` |
| `GET /api/v1/conversations/{username}` | USER | `limit`, `before` | `200` my DMs with that user | `404` unknown user |
| `GET /api/v1/announcements` | USER | `limit` (default 20), `before` | `200` | `400` |
| `GET /api/v1/presence` | USER | — | `200 [ {username, sessions, rooms[]} ]` | — |
| `GET /api/v1/me` | USER | — | `200 {username, online}` | — |
| `POST /api/v1/rooms` | ADMIN | `slug` 2–50 of `a-z 0-9 -` · `name` ≤100 · `description` ≤255 | `201` + `Location` | `400` · `403` · `409` slug exists |
| `DELETE /api/v1/rooms/{slug}` | ADMIN | — | `204` (room and its messages) | `403` · `404` |
| `POST /api/admin/announcements` | ADMIN | `{"message"}` 1–2000 | `201` stored message | `400` · `403` |
| `POST /api/admin/notifications` | ADMIN | `username`, `message` (≤2000), `level` `INFO\|SUCCESS\|WARN\|ERROR` (default INFO) | `202` | `400` · `404` unknown user |
| `POST /api/admin/users/{username}/disconnect` | ADMIN | — | `200 {username, sessionsClosed}` | `404` unknown user |

---

## Part 6 — Errors and FAQ

**The page says "Connection closed: Invalid or expired token".** Tokens last 15 minutes; click Connect again.

**I connected but receive nothing.** You only receive destinations you subscribed to, and room presence only after
`/app/rooms/{room}/join`.

**Are messages kept?** Yes: room messages, DMs and announcements are stored in PostgreSQL and available through the
REST history endpoints. Notifications and presence events are live only.

**Do multiple tabs work?** Yes. You stay "online" until your last tab closes, and DMs reach all your tabs.

**What happens behind several servers?** This service keeps live subscriptions in memory, so one user must stay on one
instance (sticky sessions) unless you switch to a shared broker (see docs/ARCHITECTURE.md).

