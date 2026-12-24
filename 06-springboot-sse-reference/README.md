# 06 · Server-Sent Events

Three live event streams (metrics, notifications, audit) with replay after reconnect, heartbeats, per-user limits and a live dashboard.

Part of the [Spring API reference collection](../README.md) — Java 21, Spring Boot 3.5, PostgreSQL + Flyway,
JWT security, Problem Details errors, OpenAPI, Micrometer/Prometheus, Testcontainers, Docker and Kubernetes.

## What it shows

- **Live dashboard** at http://localhost:8086 — sign in, open the three streams, watch a heap chart, a notification feed and the audit log, send events, run a simulation through the real API
- `GET /api/v1/sse/metrics` — JVM metrics every 5 s (only computed while someone listens)
- `GET /api/v1/sse/notifications` — broadcast or per-user notifications
- `GET /api/v1/sse/audit` — audit events as they are written (ADMIN)
- **Replay**: every event has an increasing id; on reconnect the browser sends `Last-Event-ID` and missed events are re-sent from a bounded buffer
- **Heartbeat** comments every 15 s keep proxies from closing idle streams and detect dead clients
- **Limits**: at most 6 open streams per user (429 beyond), per-stream timeouts
- Audit events and metric samples are **persisted** (PostgreSQL); history endpoints for both
- Works behind nginx (`X-Accel-Buffering: no`, `Cache-Control: no-store`)

## Quick start

```bash
docker compose -f docker/docker-compose.yml up --build      # app + postgres
```

| What | URL |
|---|---|
| Live dashboard | http://localhost:8086 |
| Streams | `/api/v1/sse/metrics`, `/api/v1/sse/notifications`, `/api/v1/sse/audit` |
| Swagger | http://localhost:8086/swagger-ui.html |

Get a token with `POST /api/v1/auth/token`, then send `Authorization: Bearer <token>`.

| User | Password | Roles |
|---|---|---|
| `admin` | `Admin@123!` | ADMIN, USER |
| `alice` | `Alice@123!` | USER |
| `bob` | `Bob@123!` | USER |

Passwords come from `ADMIN_PASSWORD`, `ALICE_PASSWORD`, `BOB_PASSWORD` (defaults above). They are for local use only.

## API

### Endpoints

| Method | Path | Who | Notes |
|---|---|---|---|
| GET | `/api/v1/sse/metrics` | user | `event: metrics` |
| GET | `/api/v1/sse/notifications` | user | `event: notification` (broadcast + yours) |
| GET | `/api/v1/sse/audit` | ADMIN | `event: audit` |
| GET | `/api/v1/metrics/current` | user | one sample |
| GET | `/api/v1/metrics/history?name=heapUsedMb&minutes=60` | user | persisted samples |
| GET | `/api/v1/audit?actor=&action=&from=&to=` | ADMIN | paged search |
| POST | `/admin/notifications` | ADMIN | `{"message","level":"INFO|SUCCESS|WARN|ERROR","username"?}` |
| POST | `/admin/audit` | ADMIN | `{"action":"DELETE","resourceType","resourceId","details"?}` |
| GET | `/admin/streams`, `/admin/streams/subscribers` | ADMIN | who is connected |
| DELETE | `/admin/streams/subscribers/{id}` | ADMIN | close one stream |

Every stream starts with `event: connected` (subscriber id, last event id), then data events with `id:` lines.

### Examples

```bash
TOKEN=$(curl -s -X POST http://localhost:8086/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}' | jq -r .accessToken)
ADMIN=$(curl -s -X POST http://localhost:8086/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"Admin@123!"}' | jq -r .accessToken)
```

```bash
# Follow notifications (curl -N disables buffering)
curl -N -H "Authorization: Bearer $TOKEN" http://localhost:8086/api/v1/sse/notifications

# In another terminal, as admin
curl -X POST http://localhost:8086/admin/notifications -H "Authorization: Bearer $ADMIN" \
  -H 'Content-Type: application/json' -d '{"message":"Deploy finished","level":"SUCCESS"}'

# Resume after a disconnect
curl -N -H "Authorization: Bearer $TOKEN" -H 'Last-Event-ID: 42' http://localhost:8086/api/v1/sse/notifications
```

Browsers: `EventSource` cannot set headers, so pass the token as `?access_token=…` (short-lived tokens only; query strings can appear in proxy logs).

## Project layout

`src/main/java/com/reference/...`: domain/ (audit events, metric samples) · application/ (SseHub, MetricsPublisher, AuditService, NotificationService) · api/ (streams, history, admin) · resources/static/index.html

## Tests

```bash
mvn test      # unit tests
mvn verify    # + integration tests, needs Docker
```

Integration (HTTP streaming client + Testcontainers PostgreSQL): auth, broadcast vs targeted notifications, Last-Event-ID replay, metrics stream, audit persistence, validation.

## More documentation

| Document | Contents |
|---|---|
| [**User guide**](USER_GUIDE.md) | Step-by-step scenarios for beginners and a full reference of every endpoint, input rule, response and error |
| [Architecture](docs/ARCHITECTURE.md) | Components, sequence diagram, design decisions |
| [Security](docs/SECURITY.md) | Authentication, authorization matrix, threats and mitigations, production checklist |
| [Deployment](docs/DEPLOYMENT.md) | Docker, Compose, Kubernetes, configuration reference, health and metrics |
| [Troubleshooting](docs/TROUBLESHOOTING.md) | Symptoms, causes and fixes |
| Swagger UI | http://localhost:8086/swagger-ui.html (when running) |
