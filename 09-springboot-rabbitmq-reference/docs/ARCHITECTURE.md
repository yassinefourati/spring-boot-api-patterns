# Architecture — RabbitMQ Messaging Patterns

Direct, topic, fanout and headers exchanges, request/reply, publisher confirms, manual acks, delayed retries and a parking lot.

## Components

```mermaid
flowchart LR
  API[MessagingController] --> PUB[Publisher<br/>confirms + returns]
  PUB --> OD{{orders.direct}} --> OQ[orders.q] --> L[Listeners<br/>manual ack]
  OQ -. reject .-> RDLX{{orders.retry.dlx}} --> RQ[orders.retry.q<br/>TTL] -. expire .-> OD
  PUB --> NT{{notifications.topic}} --> EQ[email.q] & SQ[sms.q] & CQ[critical.q]
  PUB --> BF{{broadcast.fanout}} --> CA[cache.q] & SE[search.q] & IN[instance queue]
  PUB --> RH{{reports.headers}} --> UP[urgent-pdf.q] & FI[finance.q]
  PUB --> RPC{{rpc.direct}} --> PQ[rpc.price.q] --> PR[PriceRpcListener] -. reply-to .-> PUB
  L -. park .-> PF{{parking.fanout}} --> PL[parking-lot.q] --> REC[ParkingLotListener] --> DB[(parked_messages)]
  L --> DB2[(processed_messages, message_log)]
```

Package layout: domain/ (message log, processed messages, parked messages) · application/ (ConsumerSupport, MessagingService, ParkingLotService) · messaging/ (Topology, Publisher, listeners) · config/ (topology, listener factories) · api/

Cross-cutting pieces shared by every project in the collection: JWT authentication filter and rate limiter
in front of the controllers, a global exception handler that turns every error into RFC 9457 Problem
Details, Flyway migrations as the only source of schema changes, and Micrometer metrics exported for Prometheus.

## Main flow

```mermaid
sequenceDiagram
  participant P as Publisher
  participant X as orders.direct
  participant Q as orders.q
  participant L as Listener
  participant R as orders.retry.q (TTL)
  participant PL as Parking lot
  P->>X: publish (persistent, messageId), wait for confirm
  X->>Q: route order.created
  Q->>L: deliver (attempt 1)
  L->>L: transient error
  L->>Q: basicReject(requeue=false)
  Q->>R: dead-letter (x-death count 1)
  R-->>X: TTL expires → back to orders.direct
  X->>Q: route again
  Q->>L: deliver (attempt 2 … max)
  L->>PL: publish copy with reason + original exchange/key
  L->>Q: ack
```

## Design decisions

- **Manual acks after commit**: a crash between processing and ack redelivers the message; idempotency makes that safe.
- **TTL retry queue** gives delayed retries without the delayed-message plugin; the broker counts attempts in `x-death`.
- **Parking lot instead of infinite redelivery**: poison messages leave the main queue and wait for a human.
- **Publisher confirms + mandatory** turn "fire and forget" into "the broker has it, in at least one queue".

## Data

Schema changes live in `src/main/resources/db/migration` (Flyway, applied at startup, never edited once
released). Hibernate only validates the schema (`ddl-auto: validate`).
