# Architecture — Server-Sent Events

Three live event streams (metrics, notifications, audit) with replay after reconnect, heartbeats, per-user limits and a live dashboard.

## Components

```mermaid
flowchart LR
  B[Browser EventSource / curl] -->|GET text/event-stream| SC[StreamController]
  SC --> HUB[SseHub<br/>subscribers, replay buffer, heartbeats]
  MP[MetricsPublisher @Scheduled] --> HUB
  MP --> DB[(PostgreSQL<br/>system_metrics, audit_events)]
  ADM[AdminController] --> NS[NotificationService] --> HUB
  ADM --> AS[AuditService] --> DB
  AS -->|after commit| HUB
```

Package layout: domain/ (audit events, metric samples) · application/ (SseHub, MetricsPublisher, AuditService, NotificationService) · api/ (streams, history, admin) · resources/static/index.html

Cross-cutting pieces shared by every project in the collection: JWT authentication filter and rate limiter
in front of the controllers, a global exception handler that turns every error into RFC 9457 Problem
Details, Flyway migrations as the only source of schema changes, and Micrometer metrics exported for Prometheus.

## Main flow

```mermaid
sequenceDiagram
  participant B as Browser
  participant S as StreamController
  participant H as SseHub
  participant A as Admin API
  B->>S: GET /api/v1/sse/notifications (token)
  S->>H: subscribe(user)
  H-->>B: event: connected
  A->>H: publish notification #41
  H-->>B: id: 41 / event: notification
  Note over B: network drops
  A->>H: publish notification #42 (buffered)
  B->>S: reconnect, Last-Event-ID: 41
  S->>H: subscribe + replay after 41
  H-->>B: id: 42 (replayed)
  loop every 15 s
    H-->>B: : keep-alive
  end
```

## Design decisions

- **SSE instead of WebSocket** when data flows one way: plain HTTP, automatic reconnect, `Last-Event-ID` built in, works through most proxies.
- **Global sequence ids + bounded replay buffer**: cheap, covers short disconnects; for long gaps the client calls the history endpoints.
- **Publish after commit** for audit events so the stream never shows something the database does not have.
- Single instance holds subscribers in memory. To scale out, publish through Redis pub/sub or Kafka and let each instance fan out to its own clients (and keep replay in Redis Streams).

## Data

Schema changes live in `src/main/resources/db/migration` (Flyway, applied at startup, never edited once
released). Hibernate only validates the schema (`ddl-auto: validate`).
