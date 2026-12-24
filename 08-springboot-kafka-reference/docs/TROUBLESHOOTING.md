# Troubleshooting — Kafka Event-Driven Flow

## Specific to this project

| Symptom | Likely cause | Fix |
|---|---|---|
| Orders stay `CREATED` | Consumer not running or failing | Check `/api/kafka/event-log` and `/api/kafka/dlq`; logs show retry attempts |
| `outboxPending` keeps growing in `/actuator/health` | Kafka unreachable from the app | Fix `KAFKA_BOOTSTRAP_SERVERS` (inside Docker it is `kafka:29092`, from the host `localhost:9092`) |
| `Connection to node -1 (localhost/127.0.0.1:9092) could not be established` inside Docker | Using the host listener from a container | Use `kafka:29092` |
| Same event processed twice in the event log | Shown as `DUPLICATE` — expected after a redelivery; the side effect ran once | — |
| Replay goes straight back to the DLT | The cause is not fixed | Fix data/code first; discard events that can never succeed |

## Common to all projects

| Symptom | Likely cause | Fix |
|---|---|---|
| App stops at startup with `Connection to localhost:5432 refused` | PostgreSQL not running or wrong `DB_*` | `docker compose -f docker/docker-compose.yml up -d postgres`; check `DB_HOST`/`DB_PORT` |
| `FlywayValidateException: Validate failed: Migrations have failed validation` | A migration file was edited after it ran | Never edit applied migrations; add a new `V{n}__*.sql`. Locally: drop the database and restart |
| `Schema-validation: missing column` | Entity changed without a migration | Add a Flyway migration for the column |
| Every call returns **401** | Missing `Bearer ` prefix, expired token (15 min) or a different `JWT_SECRET` than the one that signed it | Get a new token; make sure all instances share `JWT_SECRET` |
| Startup fails: `JWT_SECRET is not set: the default key is public…` | The `prod` profile is active with the default signing key | Set `JWT_SECRET`, e.g. to the output of `openssl rand -hex 32` |
| Startup fails: `The password of user '…' is empty or a public default…` | The `prod` profile is active with a demo password | Set the variable named in the message, or remove the user from `app.security.users` |
| **403** | Token is valid but lacks the role | Use `admin` for ADMIN operations |
| **429** on `/api/v1/auth/token` | 5 attempts per minute per client | Wait for `Retry-After` seconds |
| **429** everywhere behind a proxy | All clients share the proxy IP | Set `TRUST_FORWARDED_HEADER=true` (only behind a trusted proxy) |
| Port already in use | Another project or tool on `8088` | `SERVER_PORT=xxxx mvn spring-boot:run` |
| Integration tests fail with `Could not find a valid Docker environment` | Docker not running | Start Docker, or run `mvn test` for unit tests only |
| `/actuator/prometheus` empty in Grafana | Prometheus can't reach the host | Use `make monitoring-up`; on Linux the compose file maps `host.docker.internal` to the host gateway |

## Getting more information

- `GET /actuator/health` shows every health indicator with details.
- Logs are plain text locally and JSON with `traceId`/`spanId` when `SPRING_PROFILES_ACTIVE=prod`; every 500 response
  carries an `errorId`/`traceId` that appears in the matching log line.
- Raise a logger at runtime: `curl -X POST localhost:8088/actuator/loggers/com.reference -H 'Content-Type: application/json' -d '{"configuredLevel":"DEBUG"}'`
  (expose `loggers` in `management.endpoints.web.exposure.include` first, and only on trusted networks).
