# Troubleshooting — Server-Sent Events

## Specific to this project

| Symptom | Likely cause | Fix |
|---|---|---|
| Stream opens but nothing arrives until it closes | A proxy buffers the response | nginx: `proxy_buffering off;` (the app also sends `X-Accel-Buffering: no`) |
| Stream closes every 60 s | Proxy read timeout | Raise it above the heartbeat interval (15 s) |
| Dashboard: "Refused (ADMIN only?)" on Audit | Signed in as a non-admin | Sign in as `admin` |
| `429` when opening a stream | 6 streams per user already open | Close tabs, or raise `app.sse.max-streams-per-user` |
| Events missed after a long outage | Replay buffer only keeps the last 200 per channel | Reload history from `/api/v1/audit` or `/api/v1/metrics/history` |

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
| Port already in use | Another project or tool on `8086` | `SERVER_PORT=xxxx mvn spring-boot:run` |
| Integration tests fail with `Could not find a valid Docker environment` | Docker not running | Start Docker, or run `mvn test` for unit tests only |
| `/actuator/prometheus` empty in Grafana | Prometheus can't reach the host | Use `make monitoring-up`; on Linux the compose file maps `host.docker.internal` to the host gateway |

## Getting more information

- `GET /actuator/health` shows every health indicator with details.
- Logs are plain text locally and JSON with `traceId`/`spanId` when `SPRING_PROFILES_ACTIVE=prod`; every 500 response
  carries an `errorId`/`traceId` that appears in the matching log line.
- Raise a logger at runtime: `curl -X POST localhost:8086/actuator/loggers/com.reference -H 'Content-Type: application/json' -d '{"configuredLevel":"DEBUG"}'`
  (expose `loggers` in `management.endpoints.web.exposure.include` first, and only on trusted networks).
