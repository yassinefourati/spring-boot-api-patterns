# Spring Boot API Reference Collection

[![Tests](https://github.com/yassinefourati/spring-boot-api-patterns/actions/workflows/tests.yml/badge.svg?branch=main)](https://github.com/yassinefourati/spring-boot-api-patterns/actions/workflows/tests.yml)

Ten standalone Spring Boot 3.5 / Java 21 projects, one per API style or messaging technology. Each one is a
complete, deployable service with its own database, security, tests, Docker image, Kubernetes manifests and
documentation, so you can copy the one you need.

Open [`docs/index.html`](docs/index.html) in a browser for a hub page with links to every Swagger UI, live UI and infrastructure console.

## Projects

| # | Project | What it demonstrates | Port |
|---|---|---|---|
| 01 | [REST API](01-springboot-rest-api-reference) | Hexagonal REST, full auth lifecycle (refresh rotation + reuse detection, lockout, e-mail verification, reset), versioning, stock, attachments, caching | 8081 |
| 02 | [GraphQL](02-springboot-graphql-reference) | Queries, mutations, subscriptions, DataLoader batching, pagination, role checks | 8082 |
| 03 | [SOAP](03-springboot-soap-reference) | Contract-first Spring WS, XSD validation, WSDLs, SOAP faults with codes | 8083 |
| 04 | [gRPC](04-springboot-grpc-reference) | Unary, server/client/bidirectional streaming, JWT interceptor, status mapping | 8084 · gRPC 9095 |
| 05 | [WebSocket](05-springboot-websocket-reference) | STOMP chat with live UI, JWT on CONNECT, presence, DMs, persistence | 8085 |
| 06 | [SSE](06-springboot-sse-reference) | Three event streams with replay (`Last-Event-ID`), heartbeats, live dashboard | 8086 |
| 07 | [Webhooks](07-springboot-webhook-reference) | Signed outgoing webhooks with retries and DLQ; verified, idempotent GitHub/Stripe/partner receivers; SSRF protection | 8087 |
| 08 | [Kafka](08-springboot-kafka-reference) | Transactional outbox, idempotent consumers, retries, DLT + replay, event versioning | 8088 |
| 09 | [RabbitMQ](09-springboot-rabbitmq-reference) | Direct/topic/fanout/headers, RPC, publisher confirms, TTL retries, parking lot | 8089 |
| 10 | [File API](10-springboot-file-api-reference) | RustFS/S3/Azure/local storage, type detection, ClamAV, versions, thumbnails, ranges, presigned URLs | 8090 |

Every project folder contains a **`USER_GUIDE.md`** — a step-by-step guide anyone can follow (getting a token,
reading responses, real scenarios) plus a complete reference of every endpoint, input rule, response and error —
a `README.md` (features, quick start, API summary) and `docs/`
(`ARCHITECTURE.md` with Mermaid component and sequence diagrams, `SECURITY.md`, `DEPLOYMENT.md`, `TROUBLESHOOTING.md`).

## Shared conventions

| Area | Choice |
|---|---|
| Runtime | Java 21, Spring Boot 3.5, Maven; each project builds on its own (`spring-boot-starter-parent`), the root `pom.xml` only aggregates |
| Data | PostgreSQL 16, Flyway migrations, Hibernate in `validate` mode |
| Security | JWT bearer tokens (HS256, 15 min), role checks, Bucket4j rate limiting, security headers, Problem Details for 401/403 |
| Errors | RFC 9457 Problem Details everywhere (or the protocol's native format: GraphQL errors, SOAP faults, gRPC status) |
| API docs | OpenAPI 3 / Swagger UI at `/swagger-ui.html` (plus GraphiQL, WSDLs, gRPC reflection) |
| Observability | Actuator health probes, Prometheus metrics with latency histograms, trace ids in logs, OTLP export, JSON logs with `SPRING_PROFILES_ACTIVE=prod` |
| Tests | JUnit 5, Mockito, Testcontainers (`mvn test` = unit, `mvn verify` = + integration) |
| Delivery | Multi-stage Dockerfile (non-root, layered, healthcheck), per-project Compose stack, Kubernetes manifests (probes, HPA, PDB, read-only root FS) |

## Authentication

Projects 02–10: `POST /api/v1/auth/token` with one of the demo accounts, then send `Authorization: Bearer <token>`.

| User | Password | Roles |
|---|---|---|
| `admin` | `Admin@123!` | ADMIN, USER |
| `alice` | `Alice@123!` | USER |
| `bob` | `Bob@123!` | USER |

Project 01 has its own user store: `POST /api/v1/auth/login` (also `manager` / `Manager@123!`). See its README.
These credentials are for local development only.

## Getting started

Prerequisites: Java 21, Maven 3.9, Docker. Optional: `jq`, `grpcurl`.

```bash
# One project, everything in Docker
cd 08-springboot-kafka-reference
docker compose -f docker/docker-compose.yml up --build

# Or: shared infrastructure for all projects + run one from source with hot reload
make infra-up              # PostgreSQL (all 10 databases), Redis, Kafka + UI, RabbitMQ, RustFS, Jaeger, pgAdmin
make dev PROJECT=8

# Monitoring (Prometheus, Grafana dashboards, Alertmanager rules)
make monitoring-up
```

| Command | What it does |
|---|---|
| `make build [PROJECT=N]` | Package (skip tests) |
| `make test [PROJECT=N]` | Unit tests (no Docker) |
| `make itest [PROJECT=N]` | Unit + Testcontainers integration tests |
| `make run PROJECT=N` / `stop` / `logs` | The project's own Compose stack |
| `make verify-all` | Compile every project and report failures |
| `make infra-up` / `infra-down` / `infra-destroy` | Shared infrastructure |
| `make monitoring-up` / `monitoring-down` / `monitoring-reload` | Observability stack |

## Ports

| Service | URL |
|---|---|
| Apps | 8081–8090 (gRPC 9095) |
| PostgreSQL (shared) | localhost:5432 — each project's own compose uses 5433–5442 so both can run |
| pgAdmin | http://localhost:5050 (admin@example.com / admin) |
| Kafka / Kafka UI | localhost:9092 / http://localhost:8080 |
| RabbitMQ | localhost:5672 / http://localhost:15672 (guest / guest) |
| RustFS (S3 storage) | localhost:9000 / console http://localhost:9001/rustfs/console/ (minioadmin / minioadmin) |
| Redis | localhost:6379 |
| Jaeger | http://localhost:16686 (OTLP on 4318) |
| Prometheus / Grafana / Alertmanager | http://localhost:9090 / http://localhost:3000 (admin / admin) / http://localhost:9093 |

## Configuration

[`env.example`](env.example) lists every environment variable used across the projects. Each project's
`docs/DEPLOYMENT.md` has the full table for that service.

## Repository layout

```
├── 01-…10-springboot-*-reference/   standalone projects
├── docker-compose.infra.yml         shared infrastructure
├── docker-compose.monitoring.yml    Prometheus, Grafana, Alertmanager
├── infra/postgres/                  creates the ten databases
├── monitoring/                      scrape config, alert rules, dashboards
├── docs/index.html                  developer hub page
├── env.example                      all environment variables
├── Makefile
└── pom.xml                          aggregator (mvn -q test-compile builds all)
```
