# Troubleshooting — WebSocket (STOMP) Chat

## Specific to this project

| Symptom | Likely cause | Fix |
|---|---|---|
| UI shows "Connection closed: CONNECT requires an 'Authorization: Bearer <token>' header" | Client did not send the token on CONNECT | Pass `{Authorization: 'Bearer ' + token}` as the connect headers |
| `Subscription not allowed` ERROR frame | Destination outside the allow-list | Use one of the documented destinations |
| Messages from others never arrive | Not subscribed to the room topic, or different instances without a broker relay | Subscribe to `/topic/chat/{room}`; use sticky sessions or a broker relay when scaling out |
| `403` on the handshake from another origin | Origin not in `WS_ALLOWED_ORIGINS` | Add it |
| Connection drops after ~20 s behind a proxy | Proxy idle timeout shorter than heartbeats | Keep heartbeats at 10 s and raise the proxy timeout; enable WebSocket upgrade on the ingress |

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
| Port already in use | Another project or tool on `8085` | `SERVER_PORT=xxxx mvn spring-boot:run` |
| Integration tests fail with `Could not find a valid Docker environment` | Docker not running | Start Docker, or run `mvn test` for unit tests only |
| `/actuator/prometheus` empty in Grafana | Prometheus can't reach the host | Use `make monitoring-up`; on Linux the compose file maps `host.docker.internal` to the host gateway |

## Getting more information

- `GET /actuator/health` shows every health indicator with details.
- Logs are plain text locally and JSON with `traceId`/`spanId` when `SPRING_PROFILES_ACTIVE=prod`; every 500 response
  carries an `errorId`/`traceId` that appears in the matching log line.
- Raise a logger at runtime: `curl -X POST localhost:8085/actuator/loggers/com.reference -H 'Content-Type: application/json' -d '{"configuredLevel":"DEBUG"}'`
  (expose `loggers` in `management.endpoints.web.exposure.include` first, and only on trusted networks).
