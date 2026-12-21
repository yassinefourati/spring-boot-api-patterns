# Architecture — SOAP Web Services

Contract-first Spring Web Services: three XSD contracts, generated WSDLs, JAXB classes, schema validation and SOAP faults.

## Components

```mermaid
flowchart LR
  C[SOAP client] -->|POST /ws + Bearer| SEC[Spring Security JWT filter]
  SEC --> MD[MessageDispatcherServlet]
  MD --> VAL[PayloadValidatingInterceptor<br/>XSD validation]
  VAL --> EP["@Endpoint classes"]
  EP --> SVC[CatalogService]
  SVC --> REPO[(JPA repositories)] --> PG[(PostgreSQL)]
  EP -. exception .-> FR[SoapFaultResolver] -. fault .-> C
```

Package layout: domain/ (entities, exceptions) · application/ (CatalogService) · endpoint/ (@Endpoint classes, XML mapping) · config/ (WS config, fault resolver) · infrastructure/security · resources/wsdl/*.xsd

Cross-cutting pieces shared by every project in the collection: JWT authentication filter and rate limiter
in front of the controllers, a global exception handler that turns every error into RFC 9457 Problem
Details, Flyway migrations as the only source of schema changes, and Micrometer metrics exported for Prometheus.

## Main flow

```mermaid
sequenceDiagram
  participant C as Client
  participant D as MessageDispatcher
  participant V as Validator
  participant E as OrderEndpoint
  participant S as CatalogService
  participant DB as PostgreSQL
  C->>D: CreateOrderRequest (Bearer token)
  D->>V: validate against orders.xsd
  alt invalid XML
    V-->>C: SOAP Client fault (validation errors)
  end
  V->>E: JAXB object
  E->>S: createOrder(customer, lines)
  S->>DB: reserve stock (optimistic lock), insert order + lines
  DB-->>S: commit
  S-->>E: order
  E-->>C: CreateOrderResponse
```

## Design decisions

- **Contract-first** (XSD → code) rather than code-first: the WSDL is a stable, versioned artefact consumers can rely on.
- **One XSD per bounded context**, each with its own namespace and WSDL, so they evolve independently.
- **Validation in the infrastructure** (interceptor) keeps endpoints free of structural checks.
- **Faults carry codes**, so clients can branch on `NOT_FOUND`/`VALIDATION`/`FORBIDDEN` without parsing text.

## Data

Schema changes live in `src/main/resources/db/migration` (Flyway, applied at startup, never edited once
released). Hibernate only validates the schema (`ddl-auto: validate`).
