# Deployment — File API

## Run locally

**Everything in Docker** (app + its dependencies):

```bash
docker compose -f docker/docker-compose.yml up --build
```

**App from your IDE / Maven, dependencies in Docker** (hot reload with DevTools):

```bash
docker compose -f docker/docker-compose.yml up -d postgres rustfs
mvn spring-boot:run
```

**Shared infrastructure for all ten projects** (one PostgreSQL with every database, plus Kafka, RabbitMQ, RustFS, Redis, Jaeger) from the repository root:

```bash
make infra-up          # docker-compose.infra.yml
make dev PROJECT=10
```

## Build and test

```bash
mvn test        # unit tests, no Docker needed
mvn verify      # + integration tests (*IntegrationTest) on Testcontainers — needs Docker
mvn package     # target/*.jar
docker build -t ref-file-api:local .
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
kubectl rollout status deploy/ref-file-api
```

Database migrations run at startup (Flyway). With several replicas starting together, Flyway's lock
on `flyway_schema_history` ensures only one applies them.

## Health and metrics

| Endpoint | Use |
|---|---|
| `/actuator/health/liveness` | Restart the container if this fails |
| `/actuator/health/readiness` | Send traffic only when this is UP (DB reachable, storage reachable) |
| `/actuator/health` | Overall status; component details (custom indicators included) for ADMIN tokens |
| `/actuator/prometheus` | Prometheus scrape target (HTTP latency histograms, JVM, HikariCP, custom metrics) |

With `make monitoring-up` the root Prometheus/Grafana stack scrapes this service automatically.

**Tracing**: every request gets a trace id (in logs and in 500 responses). To export spans, set
`MANAGEMENT_OPENTELEMETRY_TRACING_EXPORT_OTLP_ENDPOINT=http://localhost:4318/v1/traces` and open Jaeger at http://localhost:16686
(`make infra-up` starts it). `TRACING_SAMPLE_RATE` controls the sampled share (1.0 locally, 0.1 is a common production value).

## Configuration

| Variable | Default | Purpose |
|---|---|---|
| `SERVER_PORT` | `8090` | HTTP port |
| `DB_HOST` / `DB_PORT` / `DB_NAME` | `localhost` / `5432` / `fileapi_ref` | PostgreSQL |
| `DB_USERNAME` / `DB_PASSWORD` | `postgres` / `postgres` | PostgreSQL credentials |
| `JWT_SECRET` | dev value | HMAC key for tokens — **set your own (≥ 32 bytes) outside development** |
| `JWT_EXPIRATION_MS` | `900000` | Access token lifetime (15 min) |
| `API_RATE_LIMIT_PER_MINUTE` | `100` | Requests per minute per client |
| `TRUST_FORWARDED_HEADER` | `false` | Use `X-Forwarded-For` for rate limiting — only behind a proxy you control |
| `ADMIN_PASSWORD` / `ALICE_PASSWORD` / `BOB_PASSWORD` | see README | Demo accounts — **required with `prod`**, which refuses the defaults |
| `TRACING_SAMPLE_RATE` | `1.0` | Share of requests traced |
| `MANAGEMENT_OPENTELEMETRY_TRACING_EXPORT_OTLP_ENDPOINT` | — | OTLP/HTTP endpoint to export spans (e.g. Jaeger) |
| `SPRING_PROFILES_ACTIVE` | — | `prod` switches logs to JSON and refuses to start with the default `JWT_SECRET` or demo passwords |
| `FILE_STORAGE_PROVIDER` | `minio` | `minio` (any S3-compatible server, e.g. RustFS), `s3`, `azure`, `local` |
| `S3_ENDPOINT` / `S3_PUBLIC_ENDPOINT` | `http://localhost:9000` / — | API endpoint, and the host clients use in presigned URLs |
| `S3_BUCKET` / `S3_REGION` | `file-api-uploads` / `us-east-1` | Bucket |
| `S3_ACCESS_KEY` / `S3_SECRET_KEY` | `minioadmin` | Empty → AWS default credential chain |
| `S3_PATH_STYLE` / `S3_CREATE_BUCKET` | `true` / `true` | RustFS and MinIO need path style |
| `AZURE_STORAGE_CONNECTION_STRING` / `AZURE_STORAGE_CONTAINER` | — / `file-api-uploads` | Azure Blob |
| `LOCAL_STORAGE_DIR` | `./data/files` | Local disk |
| `MAX_FILE_SIZE` / `MAX_REQUEST_SIZE` | `100MB` / `101MB` | Multipart limits |
| `VIRUS_SCAN_ENABLED` / `CLAMAV_HOST` / `CLAMAV_PORT` | `false` / `localhost` / `3310` | ClamAV |
| `VIRUS_SCAN_FAIL_OPEN` | `false` | Accept uploads unscanned while ClamAV is down |
| `app.files.allowed-content-types` | images, PDF, text, CSV, JSON, ZIP, DOCX, XLSX | Comma-separated allow-list |
