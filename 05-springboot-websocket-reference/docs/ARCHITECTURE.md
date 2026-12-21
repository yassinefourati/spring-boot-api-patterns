# Architecture — WebSocket (STOMP) Chat

Real-time rooms, private messages, presence, announcements and an activity feed over STOMP/WebSocket, with a live browser UI.

## Components

```mermaid
flowchart LR
  B[Browser UI / STOMP client] -->|SockJS /ws| WS[WebSocket transport<br/>size & time limits]
  WS --> INT[StompAuthChannelInterceptor<br/>JWT on CONNECT, destination rules, rate limit]
  INT --> CTRL[ChatController @MessageMapping]
  CTRL --> SVC[ChatService]
  SVC --> DB[(PostgreSQL<br/>rooms, messages)]
  SVC -->|after commit| BR[Broadcaster]
  BR --> BROKER[Simple broker /topic /queue]
  BROKER --> B
  EV[Connect/Disconnect events] --> PT[PresenceTracker] --> BR
  B -->|REST history| API[RoomController]
```

Package layout: domain/ (rooms, messages) · application/ (ChatService, PresenceTracker, Broadcaster) · api/ws (STOMP controller, auth interceptor, error handling) · api/rest · config/ · resources/static/index.html

Cross-cutting pieces shared by every project in the collection: JWT authentication filter and rate limiter
in front of the controllers, a global exception handler that turns every error into RFC 9457 Problem
Details, Flyway migrations as the only source of schema changes, and Micrometer metrics exported for Prometheus.

## Main flow

```mermaid
sequenceDiagram
  participant A as Alice (browser)
  participant I as Auth interceptor
  participant C as ChatController
  participant S as ChatService
  participant DB as PostgreSQL
  participant K as Broker
  participant Bob as Bob (browser)
  A->>I: CONNECT Authorization: Bearer …
  I-->>A: CONNECTED (user = alice)
  A->>I: SEND /app/chat/general {content}
  I->>I: allowed destination? within rate limit?
  I->>C: message (principal alice)
  C->>S: postToRoom(general, alice, content)
  S->>DB: insert chat_messages
  DB-->>S: commit
  S->>K: /topic/chat/general (after commit)
  K-->>Bob: MESSAGE
  K-->>A: MESSAGE
```

## Design decisions

- **STOMP** gives pub/sub, per-user queues and a client library ecosystem on top of raw WebSocket.
- **Authenticate the STOMP CONNECT**, not the HTTP handshake: browsers cannot set headers on the WebSocket upgrade, and a CONNECT header works for SockJS too.
- **Persist, then broadcast after commit** — no "ghost" messages that disappear on reload.
- **Simple broker** keeps the demo self-contained. For several instances, switch to `enableStompBrokerRelay` (RabbitMQ STOMP plugin) and move presence to Redis; until then use session affinity (the k8s Service sets `sessionAffinity: ClientIP`).

## Data

Schema changes live in `src/main/resources/db/migration` (Flyway, applied at startup, never edited once
released). Hibernate only validates the schema (`ddl-auto: validate`).
