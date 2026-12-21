# 05 · WebSocket (STOMP) Chat

Real-time rooms, private messages, presence, announcements and an activity feed over STOMP/WebSocket, with a live browser UI.

Part of the [Spring API reference collection](../README.md) — Java 21, Spring Boot 3.3, PostgreSQL + Flyway,
JWT security, Problem Details errors, OpenAPI, Micrometer/Prometheus, Testcontainers, Docker and Kubernetes.

## What it shows

- **Live UI** at http://localhost:8085 — sign in, join rooms, chat, DM, see who is online, push admin announcements, watch raw frames and latency
- STOMP over WebSocket with SockJS fallback (`/ws`); raw WebSocket clients use `/ws/websocket`
- **JWT on the STOMP `CONNECT` frame** (`Authorization: Bearer …`); the sender of every message comes from the token, never from the payload
- Subscriptions restricted to known destinations; clients can only send to `/app/**` (never straight to `/topic`)
- Per-user **rate limit** on sent frames (20 / 10 s by default); over the limit the frame is dropped and the user gets a 429 on `/user/queue/errors`
- Errors from handlers go only to the sender on `/user/queue/errors` in a Problem-Details-like shape; the connection stays open
- **Persistence**: room messages, DMs and announcements are stored first and broadcast only after commit, so history (REST) and live (STOMP) always agree
- **Presence** tracked server-side from connect/disconnect events (multiple tabs per user handled); admins can force-disconnect a user
- Heartbeats (10 s) detect dead connections; message size, send buffer and send time limits protect the server

## Quick start

```bash
docker compose -f docker/docker-compose.yml up --build      # app + postgres
```

| What | URL |
|---|---|
| Live UI | http://localhost:8085 |
| STOMP endpoint | `http://localhost:8085/ws` (SockJS) · `ws://localhost:8085/ws/websocket` (raw) |
| REST + Swagger | http://localhost:8085/swagger-ui.html |

Get a token with `POST /api/v1/auth/token`, then send `Authorization: Bearer <token>`.

| User | Password | Roles |
|---|---|---|
| `admin` | `Admin@123!` | ADMIN, USER |
| `alice` | `Alice@123!` | USER |
| `bob` | `Bob@123!` | USER |

Passwords come from `ADMIN_PASSWORD`, `ALICE_PASSWORD`, `BOB_PASSWORD` (defaults above). They are for local use only.

## API

### STOMP destinations

| Direction | Destination | Payload / meaning |
|---|---|---|
| send | `/app/chat/{room}` | `{"content":"…"}` → broadcast on `/topic/chat/{room}` |
| send | `/app/private/{username}` | `{"content":"…"}` → `/user/queue/private` of both users |
| send | `/app/rooms/{room}/join`, `/app/rooms/{room}/leave` | presence in a room |
| send | `/app/ping` | `{"clientTs": 123}` → reply on `/user/queue/pong` |
| subscribe | `/topic/chat/{room}` | room messages |
| subscribe | `/topic/presence`, `/topic/presence/{room}` | ONLINE/OFFLINE, USER_JOINED/USER_LEFT |
| subscribe | `/topic/announcements`, `/topic/activity` | announcements, activity feed |
| subscribe | `/user/queue/private`, `/user/queue/notifications`, `/user/queue/errors` | per-user queues |

### REST

| Method | Path | Who |
|---|---|---|
| GET | `/api/v1/rooms`, `/api/v1/rooms/{slug}` | user |
| GET | `/api/v1/rooms/{slug}/messages?before=&limit=` | user — history, oldest → newest |
| POST | `/api/v1/rooms/{slug}/messages` | user — post from an integration (delivered live) |
| GET | `/api/v1/conversations/{username}` | user — my DMs with that user |
| GET | `/api/v1/announcements`, `/api/v1/presence`, `/api/v1/me` | user |
| POST/DELETE | `/api/v1/rooms`, `/api/v1/rooms/{slug}` | ADMIN |
| POST | `/api/admin/announcements`, `/api/admin/notifications`, `/api/admin/users/{u}/disconnect` | ADMIN |

### Example (JavaScript client)

```js
const { accessToken } = await (await fetch('/api/v1/auth/token', {
  method: 'POST', headers: {'Content-Type': 'application/json'},
  body: JSON.stringify({username: 'alice', password: 'Alice@123!'}) })).json();
const client = Stomp.over(new SockJS('/ws'));
client.connect({ Authorization: 'Bearer ' + accessToken }, () => {
  client.subscribe('/topic/chat/general', m => console.log(JSON.parse(m.body)));
  client.subscribe('/user/queue/errors', m => console.warn(JSON.parse(m.body)));
  client.send('/app/rooms/general/join', {}, '{}');
  client.send('/app/chat/general', {}, JSON.stringify({ content: 'Hello!' }));
});
```

## Project layout

`src/main/java/com/reference/...`: domain/ (rooms, messages) · application/ (ChatService, PresenceTracker, Broadcaster) · api/ws (STOMP controller, auth interceptor, error handling) · api/rest · config/ · resources/static/index.html

## Tests

```bash
mvn test      # unit tests
mvn verify    # + integration tests, needs Docker
```

Integration (real STOMP client over SockJS + Testcontainers PostgreSQL): CONNECT auth, broadcast + persistence, DMs, per-user errors, presence, announcements, admin authorization and validation.

## More documentation

| Document | Contents |
|---|---|
| [**User guide**](USER_GUIDE.md) | Step-by-step scenarios for beginners and a full reference of every endpoint, input rule, response and error |
| [Architecture](docs/ARCHITECTURE.md) | Components, sequence diagram, design decisions |
| [Security](docs/SECURITY.md) | Authentication, authorization matrix, threats and mitigations, production checklist |
| [Deployment](docs/DEPLOYMENT.md) | Docker, Compose, Kubernetes, configuration reference, health and metrics |
| [Troubleshooting](docs/TROUBLESHOOTING.md) | Symptoms, causes and fixes |
| Swagger UI | http://localhost:8085/swagger-ui.html (when running) |
