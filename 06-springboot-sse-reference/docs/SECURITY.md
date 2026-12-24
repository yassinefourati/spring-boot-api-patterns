# Security — Server-Sent Events

## Authentication

`POST /api/v1/auth/token` with `{"username": "...", "password": "..."}` returns a signed JWT (HS256, 15 minutes)
carrying the user's roles. Every other call sends `Authorization: Bearer <token>`.
The filter rejects missing, malformed, expired or wrongly signed tokens with **401** and a Problem Details body;
a valid token without the needed role gets **403**.

The demo accounts live in `app.security.users` (BCrypt-hashed at startup). In production, point `JwtService`
at your identity provider's signing key or JWKS, or reuse project 01's database-backed user store.

## Built-in protections

| Concern | What the service does |
|---|---|
| Brute force on the token endpoint | 5 attempts per minute per client, then **429** with `Retry-After` |
| API abuse | 100 requests per minute per client (Bucket4j), **429** beyond |
| Client IP spoofing | `X-Forwarded-For` is ignored unless `TRUST_FORWARDED_HEADER=true` |
| Input validation | Bean Validation on every request body and parameter → **400** with a field → message map |
| Error leakage | Problem Details (RFC 9457) everywhere; stack traces never leave the server; 500s carry an `errorId` to find the log line |
| Security headers | CSP, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `frame-ancestors 'none'` |
| Sessions / CSRF | Stateless (no cookies), so CSRF tokens are not needed |
| SQL injection | JPA / parameterised queries only |
| Secrets | Read from environment variables; nothing secret is logged |

## Authorization

| Path | Rule |
|---|---|
| `/`, `/index.html` | public (the page itself has no data) |
| `/api/v1/sse/metrics`, `/api/v1/sse/notifications`, `/api/v1/metrics/**` | authenticated |
| `/api/v1/sse/audit`, `/api/v1/audit` | ADMIN (checked in the filter chain and on the method) |
| `/admin/**` | ADMIN |

## SSE-specific risks

| Risk | Mitigation |
|---|---|
| Token in the query string (EventSource) | Accepted only on this service; tokens live 15 minutes; prefer `fetch()`-based SSE clients that can send headers |
| Connection exhaustion | 6 streams per user, timeouts per stream, heartbeat drops dead clients |
| Notifications leaking to other users | Targeted events are delivered and replayed only to their user |
| Async dispatch errors after the response started | Async/error dispatches are permitted in Spring Security so completed streams close cleanly |

## Production checklist

- [ ] Set `JWT_SECRET` (≥ 32 random bytes) from a secret store — with the `prod` profile the application does not start with the public default; rotate by deploying a new key.
- [ ] Set `ADMIN_PASSWORD`, `ALICE_PASSWORD` and `BOB_PASSWORD` (or remove the users from `app.security.users`): with the `prod` profile the application does not start with the public defaults.
- [ ] Replace the demo users with your identity provider.
- [ ] Serve only over HTTPS (TLS at the ingress/load balancer).
- [ ] Set `TRUST_FORWARDED_HEADER=true` only when a trusted proxy sets `X-Forwarded-For`.
- [ ] Restrict `/actuator/prometheus` to the monitoring network (it is public by default for local scraping).
- [ ] Run as the non-root user from the Dockerfile with a read-only root filesystem (see `k8s/deployment.yml`).
- [ ] Configure the reverse proxy for streaming (no buffering, read timeout > heartbeat interval).
