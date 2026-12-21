# Architecture — Kafka Event-Driven Flow

Transactional outbox, idempotent consumers, retries with backoff, dead-letter topics with replay, and versioned events.

## Components

```mermaid
flowchart LR
  API[REST controllers] --> SVC[OrderService / UserEventsService]
  SVC -->|same transaction| DB[(orders + outbox_events)]
  RELAY[OutboxPublisher<br/>SKIP LOCKED] --> DB
  RELAY -->|acks=all, key = aggregate id| K[(Kafka topics)]
  K --> L[Listeners<br/>fulfilment / notifications groups]
  L --> IC[IdempotentConsumer<br/>processed_events + event log]
  IC --> DB
  L -. retries exhausted / permanent .-> DLT[(*.DLT topics)]
  DLT --> REC[DeadLetterListener] --> DLE[(dead_letter_events)]
  DLE -->|replay| K
```

Package layout: domain/ (orders, outbox, processed events, event log, dead letters) · application/ (services, OutboxPublisher, IdempotentConsumer, DeadLetterService) · messaging/ (envelope, codec, listeners) · config/KafkaConfig · api/

Cross-cutting pieces shared by every project in the collection: JWT authentication filter and rate limiter
in front of the controllers, a global exception handler that turns every error into RFC 9457 Problem
Details, Flyway migrations as the only source of schema changes, and Micrometer metrics exported for Prometheus.

## Main flow

```mermaid
sequenceDiagram
  participant C as Client
  participant S as OrderService
  participant DB as PostgreSQL
  participant R as OutboxPublisher
  participant K as Kafka
  participant F as Fulfilment consumer
  C->>S: POST /api/orders
  S->>DB: insert order + outbox row (one transaction)
  S-->>C: 201 (status CREATED)
  R->>DB: lock pending rows
  R->>K: send order.created (key = orderId), wait for ack
  R->>DB: mark PUBLISHED
  K->>F: order.created
  F->>DB: already processed? no → confirm order, insert processed_events (one transaction)
  alt transient error
    F-->>F: retry with backoff, then order.created.DLT
  end
```

## Design decisions

- **Outbox over dual writes**: writing to the DB and Kafka separately can lose events or publish rolled-back ones; the outbox makes them atomic.
- **At-least-once + idempotency** instead of Kafka transactions end to end: simpler, works with any side effect (DB, HTTP, e-mail).
- **Blocking retries with backoff** keep per-key order; non-blocking retry topics would reorder events for the same order.
- **Envelope + upcasters**: producers and consumers can be deployed independently while a schema changes. For many teams/services, move schemas to a registry (Avro/Protobuf + Schema Registry).

## Data

Schema changes live in `src/main/resources/db/migration` (Flyway, applied at startup, never edited once
released). Hibernate only validates the schema (`ddl-auto: validate`).
