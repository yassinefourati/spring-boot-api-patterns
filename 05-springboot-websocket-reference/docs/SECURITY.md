# Security — WebSocket (STOMP) Chat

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

| What | Rule |
|---|---|
| WebSocket handshake `/ws/**` | open (no secrets exchanged before CONNECT) |
| STOMP `CONNECT` | valid JWT required, else STOMP `ERROR` frame and the socket closes |
| `SUBSCRIBE` | only `/topic/chat/{room}`, `/topic/presence[/{room}]`, `/topic/announcements`, `/topic/activity`, `/user/queue/{private,notifications,errors,pong}` |
| `SEND` | only `/app/**`; rate limited per user |
| Room create/delete, announcements, notifications, force-disconnect | ADMIN |

## WebSocket-specific risks

| Risk | Mitigation |
|---|---|
| Cross-site WebSocket hijacking | No cookies are used; the token must be sent explicitly. Allowed origins are configurable (`WS_ALLOWED_ORIGINS`) |
| Impersonation | Sender is always the authenticated principal |
| Reading other users' queues | `/user/...` destinations are resolved by the broker to the caller's own session |
| Flooding | Per-user frame rate limit, 16 KB message limit, send buffer/time limits, `timeToFirstMessage` closes idle sockets |
| XSS through chat content | The UI escapes all user content before inserting it into the page |
| Token expiry during a long session | The connection stays authenticated until it closes; reconnect with a new token. Use force-disconnect to cut a user off immediately |

## Production checklist

- [ ] Set `JWT_SECRET` (≥ 32 random bytes) from a secret store — with the `prod` profile the application does not start with the public default; rotate by deploying a new key.
- [ ] Set `ADMIN_PASSWORD`, `ALICE_PASSWORD` and `BOB_PASSWORD` (or remove the users from `app.security.users`): with the `prod` profile the application does not start with the public defaults.
- [ ] Replace the demo users with your identity provider.
- [ ] Serve only over HTTPS (TLS at the ingress/load balancer).
- [ ] Set `TRUST_FORWARDED_HEADER=true` only when a trusted proxy sets `X-Forwarded-For`.
- [ ] Restrict `/actuator/prometheus` to the monitoring network (it is public by default for local scraping).
- [ ] Run as the non-root user from the Dockerfile with a read-only root filesystem (see `k8s/deployment.yml`).
- [ ] Set `WS_ALLOWED_ORIGINS` to your real front-end origins.
- [ ] For more than one instance: broker relay + shared presence store, or sticky sessions.
