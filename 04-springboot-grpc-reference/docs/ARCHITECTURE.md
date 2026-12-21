# Architecture — gRPC Service

All four gRPC call types — unary, server streaming, client streaming and bidirectional — with JWT auth, status mapping, deadlines and a Java client.

## Components

```mermaid
flowchart LR
  C[gRPC client] -->|HTTP/2 :9095<br/>authorization metadata| INT[JwtServerInterceptor]
  INT --> SVC[ProductGrpcService]
  SVC --> CAT[ProductCatalog]
  CAT --> REPO[(ProductRepository)] --> PG[(PostgreSQL)]
  SVC -. exception .-> ADV["@GrpcAdvice GrpcErrors"] -. Status .-> C
  H[HTTP :8084] --> TOK[POST /api/v1/auth/token]
```

Package layout: domain/ (entity, repository, exceptions) · application/ (ProductCatalog) · endpoint/ (gRPC service, interceptor, error mapping, proto mapper) · client/ (ProductGrpcClient) · src/main/proto

Cross-cutting pieces shared by every project in the collection: JWT authentication filter and rate limiter
in front of the controllers, a global exception handler that turns every error into RFC 9457 Problem
Details, Flyway migrations as the only source of schema changes, and Micrometer metrics exported for Prometheus.

## Main flow

```mermaid
sequenceDiagram
  participant C as Client
  participant I as JwtServerInterceptor
  participant S as ProductGrpcService
  participant P as ProductCatalog
  C->>I: NegotiatePrice (stream open, Bearer token)
  I->>I: verify JWT, put roles in Context
  I->>S: call
  S->>S: require ADMIN
  loop each proposal
    C->>S: PriceProposal
    S->>P: negotiate(product, price)
    P-->>S: accepted / rejected
    S-->>C: PriceDecision
  end
  C->>S: onCompleted
  S-->>C: onCompleted
```

## Design decisions

- **gRPC for service-to-service** traffic: binary, typed contracts, HTTP/2 multiplexing and streaming.
- **Auth in an interceptor**, not in each method; the role check stays explicit per RPC.
- **Status codes, not error messages**, are the API: clients branch on `Status.Code`.
- **Streaming errors are sent through the observer** (`onError`), never thrown, so the call terminates cleanly.

## Data

Schema changes live in `src/main/resources/db/migration` (Flyway, applied at startup, never edited once
released). Hibernate only validates the schema (`ddl-auto: validate`).
