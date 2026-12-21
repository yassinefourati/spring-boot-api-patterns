# Architecture — GraphQL API

Spring for GraphQL with queries, mutations, subscriptions over WebSocket, DataLoader batching, pagination and role checks.

## Components

```mermaid
flowchart LR
  C[Client / GraphiQL] -->|HTTP POST /graphql| GQL[Spring GraphQL]
  C -->|WebSocket /graphql-ws| GQL
  GQL --> CTRL["@QueryMapping / @MutationMapping controllers"]
  GQL --> BATCH["@BatchMapping RelationsController"]
  CTRL --> SVC[Application services]
  BATCH --> REPO
  SVC --> REPO[(JPA repositories)]
  SVC -->|after commit| EVT[DomainEvents sinks]
  EVT --> SUB["@SubscriptionMapping streams"]
  REPO --> PG[(PostgreSQL)]
```

Package layout: domain/ (entities, rules) · application/ (services, inputs, DomainEvents) · api/ (GraphQL controllers, batch loaders) · config/ (scalars, error resolver) · infrastructure/security

Cross-cutting pieces shared by every project in the collection: JWT authentication filter and rate limiter
in front of the controllers, a global exception handler that turns every error into RFC 9457 Problem
Details, Flyway migrations as the only source of schema changes, and Micrometer metrics exported for Prometheus.

## Main flow

```mermaid
sequenceDiagram
  participant C as Client
  participant G as GraphQL
  participant O as OrderService
  participant DB as PostgreSQL
  participant S as Subscribers
  C->>G: mutation createOrder(input)
  G->>G: validate input, @PreAuthorize
  G->>O: create(input)
  O->>DB: lock products (version), reserve stock, insert order + items
  DB-->>O: commit
  O-->>S: orderCreated / productStockChanged (after commit)
  O-->>G: Order
  G->>DB: batch load customer, items, products (DataLoader)
  G-->>C: data.createOrder
```

## Design decisions

- **Schema-first** keeps the contract reviewable and lets clients generate types.
- **Batch loading** (`@BatchMapping`) is mandatory for list fields that reference other entities; without it a page of 20 orders costs 1 + 20×3 queries.
- **Events after commit** (`@TransactionalEventListener`) so subscribers never see data that was rolled back.
- **Offset pagination** is simple and fits admin UIs; for infinite scrolling over large tables, switch to cursor (Relay) pagination.

## Data

Schema changes live in `src/main/resources/db/migration` (Flyway, applied at startup, never edited once
released). Hibernate only validates the schema (`ddl-auto: validate`).
