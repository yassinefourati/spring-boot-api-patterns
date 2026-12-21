# Architecture — Webhooks (incoming and outgoing)

Signed outgoing webhooks with retries and a dead-letter queue, and verified, idempotent receivers for GitHub, Stripe and partner webhooks.

## Components

```mermaid
flowchart LR
  subgraph Outgoing
    API[EventController] --> PUB[EventPublisher]
    PUB --> DEL[(webhook_deliveries)]
    W[DeliveryWorker<br/>SKIP LOCKED + lease] --> DEL
    W -->|SSRF check, signed POST| R[Subscriber URL]
    W --> DLQ[(webhook_dlq)]
  end
  subgraph Incoming
    P[GitHub / Stripe / partner] -->|signed POST| IN[IncomingWebhookController]
    IN -->|verify HMAC| SVC[IncomingWebhookService]
    SVC --> EV[(incoming_webhook_events<br/>unique source+id)]
    SVC -->|bridge| PUB
  end
```

Package layout: domain/ (endpoints, deliveries, dead letters, incoming events) · application/ (EndpointService, EventPublisher, DeliveryWorker, DeliveryService, IncomingWebhookService) · api/ · infrastructure/security (HMAC, SSRF)

Cross-cutting pieces shared by every project in the collection: JWT authentication filter and rate limiter
in front of the controllers, a global exception handler that turns every error into RFC 9457 Problem
Details, Flyway migrations as the only source of schema changes, and Micrometer metrics exported for Prometheus.

## Main flow

```mermaid
sequenceDiagram
  participant A as Admin
  participant P as EventPublisher
  participant DB as PostgreSQL
  participant W as DeliveryWorker
  participant R as Receiver
  A->>P: POST /api/webhooks/events
  P->>DB: insert delivery per endpoint (PENDING)
  DB-->>P: commit → kick worker
  W->>DB: claim batch (FOR UPDATE SKIP LOCKED, lease)
  W->>W: SSRF re-check, sign
  W->>R: POST (attempt 1)
  R-->>W: 503
  W->>DB: PENDING, next_retry_at = now + backoff
  W->>R: POST (attempt 2)
  R-->>W: 200
  W->>DB: SUCCEEDED
```

## Design decisions

- **Database-backed queue** for deliveries: no extra infrastructure, exactly the same transaction as the business change, and full history for support.
- **At-least-once** delivery with a stable event id; receivers de-duplicate.
- **Timestamped signatures** prevent replaying an old captured request.
- **Store first, process second** for incoming webhooks: providers only need a fast 2xx; processing can be retried by us.

## Data

Schema changes live in `src/main/resources/db/migration` (Flyway, applied at startup, never edited once
released). Hibernate only validates the schema (`ddl-auto: validate`).
