# Deployment — RabbitMQ Messaging Patterns

## Run locally

**Everything in Docker** (app + its dependencies):

```bash
docker compose -f docker/docker-compose.yml up --build
```

**App from your IDE / Maven, dependencies in Docker** (hot reload with DevTools):

```bash
docker compose -f docker/docker-compose.yml up -d postgres rabbitmq
mvn spring-boot:run
```

**Shared infrastructure for all ten projects** (one PostgreSQL with every database, plus Kafka, RabbitMQ, RustFS, Redis, Jaeger) from the repository root:

```bash
make infra-up          # docker-compose.infra.yml
make dev PROJECT=9
```

## Build and test

```bash
mvn test        # unit tests, no Docker needed
mvn verify      # + integration tests (*IntegrationTest) on Testcontainers — needs Docker
mvn package     # target/*.jar
docker build -t ref-rabbitmq:local .
```

The Dockerfile is multi-stage (Maven build → JRE 21 Alpine), runs as a non-root user, uses Spring Boot
layers for small image updates and has a `HEALTHCHECK` on `/actuator/health/liveness`.

## Kubernetes

`k8s/deployment.yml` contains a ConfigMap, a Secret template (replace every `CHANGE_ME`), a Deployment
(2 replicas, rolling updates with zero unavailable pods, startup/liveness/readiness probes, resource
requests/limits, non-root, read-only root filesystem, `/tmp` as `emptyDir`), a Service, a
HorizontalPodAutoscaler (CPU 70 %, 2–6 pods) and a PodDisruptionBudget.

```bash
kubectl apply -f k8s/deployment.yml
kubectl rollout status deploy/ref-rabbitmq
```

Database migrations run at startup (Flyway). With several replicas starting together, Flyway's lock
on `flyway_schema_history` ensures only one applies them.

## Health and metrics

| Endpoint | Use |
|---|---|
| `/actuator/health/liveness` | Restart the container if this fails |
| `/actuator/health/readiness` | Send traffic only when this is UP (DB reachable, RabbitMQ reachable) |
| `/actuator/health` | Overall status; component details (custom indicators included) for ADMIN tokens |
| `/actuator/prometheus` | Prometheus scrape target (HTTP latency histograms, JVM, HikariCP, custom metrics) |

With `make monitoring-up` the root Prometheus/Grafana stack scrapes this service automatically.

**Tracing**: every request gets a trace id (in logs and in 500 responses). To export spans, set
`MANAGEMENT_OPENTELEMETRY_TRACING_EXPORT_OTLP_ENDPOINT=http://localhost:4318/v1/traces` and open Jaeger at http://localhost:16686
(`make infra-up` starts it). `TRACING_SAMPLE_RATE` controls the sampled share (1.0 locally, 0.1 is a common production value).

## Configuration

| Variable | Default | Purpose |
|---|---|---|
| `SERVER_PORT` | `8089` | HTTP port |
| `DB_HOST` / `DB_PORT` / `DB_NAME` | `localhost` / `5432` / `rabbitmq_ref` | PostgreSQL |
| `DB_USERNAME` / `DB_PASSWORD` | `postgres` / `postgres` | PostgreSQL credentials |
| `JWT_SECRET` | dev value | HMAC key for tokens — **set your own (≥ 32 bytes) outside development** |
| `JWT_EXPIRATION_MS` | `900000` | Access token lifetime (15 min) |
| `API_RATE_LIMIT_PER_MINUTE` | `100` | Requests per minute per client |
| `TRUST_FORWARDED_HEADER` | `false` | Use `X-Forwarded-For` for rate limiting — only behind a proxy you control |
| `ADMIN_PASSWORD` / `ALICE_PASSWORD` / `BOB_PASSWORD` | see README | Demo accounts — **required with `prod`**, which refuses the defaults |
| `TRACING_SAMPLE_RATE` | `1.0` | Share of requests traced |
| `MANAGEMENT_OPENTELEMETRY_TRACING_EXPORT_OTLP_ENDPOINT` | — | OTLP/HTTP endpoint to export spans (e.g. Jaeger) |
| `SPRING_PROFILES_ACTIVE` | — | `prod` switches logs to JSON and refuses to start with the default `JWT_SECRET` or demo passwords |
| `RABBITMQ_HOST` / `RABBITMQ_PORT` | `localhost` / `5672` | Broker |
| `RABBITMQ_USERNAME` / `RABBITMQ_PASSWORD` / `RABBITMQ_VHOST` | `guest` / `guest` / `/` | Credentials |
| `RABBIT_MAX_ATTEMPTS` | `4` | Deliveries of an order message before it is parked |
| `app.rabbit.retry.delay` | `PT5S` | Wait between attempts (TTL of the retry queue) |
| `app.rabbit.confirm-timeout` | `PT5S` | How long to wait for a publisher confirm |
