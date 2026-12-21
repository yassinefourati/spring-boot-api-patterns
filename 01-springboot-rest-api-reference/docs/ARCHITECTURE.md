# Architecture — REST API

Hexagonal REST service: products, stock, users, full authentication lifecycle (refresh rotation, lockout, e-mail verification, password reset), versioning and attachments.

## Components

```mermaid
flowchart LR
  C[Client] --> F[Filters<br/>rate limit → JWT]
  F --> WEB[Controllers + DTO validation]
  WEB --> UC[Use cases<br/>AuthService, ProductService, StockService, UserService]
  UC --> DOM[Domain model + rules]
  UC --> PORTS[[Output ports]]
  PORTS --> JPA[Persistence adapters] --> PG[(PostgreSQL)]
  PORTS --> CACHE[(Redis cache)]
  PORTS --> MAIL[E-mail adapter]
  PORTS --> AUD[Audit adapter]
  WEB -. exceptions .-> GEH[GlobalExceptionHandler<br/>Problem Details]
```

Package layout: domain/ (models, exceptions) · application/ (use cases, ports, services) · infrastructure/adapter/in/web (controllers, DTOs, advice) · infrastructure/adapter/out (persistence, mail, audit, storage) · infrastructure/security, config, metrics

Cross-cutting pieces shared by every project in the collection: JWT authentication filter and rate limiter
in front of the controllers, a global exception handler that turns every error into RFC 9457 Problem
Details, Flyway migrations as the only source of schema changes, and Micrometer metrics exported for Prometheus.

## Main flow

```mermaid
sequenceDiagram
  participant C as Client
  participant A as AuthService
  participant DB as PostgreSQL
  C->>A: POST /auth/login
  A->>DB: user locked? password ok?
  alt wrong password
    A->>DB: increment attempts (lock after 5)
    A-->>C: 401
  end
  A->>DB: store refresh token (family F)
  A-->>C: access (15 min) + refresh (7 days)
  C->>A: POST /auth/refresh (R1)
  A->>DB: R1 valid? revoke R1, store R2 (family F)
  A-->>C: new access + R2
  C->>A: POST /auth/refresh (R1 again — stolen copy)
  A->>DB: R1 already used → revoke all tokens of the user
  A-->>C: 422 TOKEN_REUSE (all sessions revoked, metric + log)
```

## Design decisions

- **Ports and adapters** keep business rules testable without Spring and make infrastructure replaceable.
- **Short access tokens + rotating refresh tokens** limit the damage of a leaked token; reuse detection catches theft.
- **No account enumeration**: forgot-password answers the same whether the e-mail exists or not.
- **Optimistic locking** on products prevents lost updates without database locks.
- **Explicit API versions in the path** are easy to route, cache and document; v1 and v2 coexist.

## Data

Schema changes live in `src/main/resources/db/migration` (Flyway, applied at startup, never edited once
released). Hibernate only validates the schema (`ddl-auto: validate`).
