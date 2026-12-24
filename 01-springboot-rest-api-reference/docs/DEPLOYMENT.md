# Deployment — REST API

## Run locally

**Everything in Docker** (app + its dependencies):

```bash
docker compose -f docker/docker-compose.yml up --build
```

**App from your IDE / Maven, dependencies in Docker** (hot reload with DevTools):

```bash
docker compose -f docker/docker-compose.yml up -d postgres redis
mvn spring-boot:run
```

**Shared infrastructure for all ten projects** (one PostgreSQL with every database, plus Kafka, RabbitMQ, RustFS, Redis, Jaeger) from the repository root:

```bash
make infra-up          # docker-compose.infra.yml
make dev PROJECT=1
```

## Build and test

```bash
mvn test        # unit tests, no Docker needed
mvn verify      # + integration tests (*IntegrationTest) on Testcontainers — needs Docker
mvn package     # target/*.jar
docker build -t ref-rest-api:local .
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
kubectl rollout status deploy/ref-rest-api
```

Database migrations run at startup (Flyway). With several replicas starting together, Flyway's lock
on `flyway_schema_history` ensures only one applies them.

## Health and metrics

| Endpoint | Use |
|---|---|
| `/actuator/health/liveness` | Restart the container if this fails |
| `/actuator/health/readiness` | Send traffic only when this is UP (DB reachable, Redis reachable (when CACHE_TYPE=redis)) |
| `/actuator/health` | Overall status; component details (custom indicators included) for ADMIN tokens |
| `/actuator/prometheus` | Prometheus scrape target (HTTP latency histograms, JVM, HikariCP, custom metrics) |

With `make monitoring-up` the root Prometheus/Grafana stack scrapes this service automatically.

**Tracing**: every request gets a trace id (in logs and in 500 responses). To export spans, set
`MANAGEMENT_OPENTELEMETRY_TRACING_EXPORT_OTLP_ENDPOINT=http://localhost:4318/v1/traces` and open Jaeger at http://localhost:16686
(`make infra-up` starts it). `TRACING_SAMPLE_RATE` controls the sampled share (1.0 locally, 0.1 is a common production value).

## Configuration

| Variable | Default | Purpose |
|---|---|---|
| `SERVER_PORT` | `8081` | HTTP port |
| `DB_HOST` / `DB_PORT` / `DB_NAME` | `localhost` / `5432` / `rest_ref` | PostgreSQL |
| `DB_USERNAME` / `DB_PASSWORD` | `postgres` / `postgres` | PostgreSQL credentials |
| `JWT_SECRET` | dev value | HMAC key for tokens — **set your own (≥ 32 bytes) outside development** |
| `JWT_EXPIRATION_MS` | `900000` | Access token lifetime (15 min) |
| `API_RATE_LIMIT_PER_MINUTE` | `100` | Requests per minute per client |
| `TRUST_FORWARDED_HEADER` | `false` | Use `X-Forwarded-For` for rate limiting — only behind a proxy you control |
| `ADMIN_PASSWORD` / `ALICE_PASSWORD` / `BOB_PASSWORD` / `MANAGER_PASSWORD` | — | Replace the demo passwords of the seeded users at startup (a password changed later in the app is kept). With `prod`, `ADMIN_PASSWORD` is required and demo users without their own password are deactivated |
| `TRACING_SAMPLE_RATE` | `1.0` | Share of requests traced |
| `MANAGEMENT_OPENTELEMETRY_TRACING_EXPORT_OTLP_ENDPOINT` | — | OTLP/HTTP endpoint to export spans (e.g. Jaeger) |
| `SPRING_PROFILES_ACTIVE` | — | `prod` switches logs to JSON and refuses to start with the default `JWT_SECRET` or the demo admin password |
| `JWT_REFRESH_MS` | `604800000` | Refresh token lifetime (7 days) |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | `localhost` / `6379` / — | Cache |
| `CACHE_TYPE` | `redis` | `simple` to run without Redis |
| `CORS_ORIGINS` | `http://localhost:3000,http://localhost:4200` | Allowed browser origins |
| `APP_BASE_URL` | `http://localhost:8081` | Used in e-mail links |
| `STORAGE_PATH` | `./uploads` | Attachments directory |
| `EMAIL_VERIFY_EXPIRY_HOURS` / `PASSWORD_RESET_EXPIRY_MINUTES` | `24` / `30` | Token lifetimes |
