# Security — Webhooks (incoming and outgoing)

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
| `/webhooks/incoming/**` | public, authenticated by HMAC signature |
| `/api/webhooks/**` | ADMIN |

## Webhook-specific risks

| Risk | Mitigation |
|---|---|
| SSRF (registering `http://169.254.169.254/…`, internal hosts) | Scheme/credential checks, DNS resolution with private/loopback/link-local/CGNAT/ULA/metadata blocking, at registration and before each attempt; no redirects |
| Forged incoming webhooks | HMAC verification with constant-time comparison; unknown generic sources → 404 |
| Replay of captured requests | Timestamp tolerance (5 min) for Stripe and generic sources; idempotency on provider event id |
| Secret exposure | Secrets generated server-side, returned only on create/rotate, masked elsewhere |
| Slow/hostile receivers | Connect and read timeouts, response bodies truncated, deliveries run on virtual threads |
| Large payloads | 1 MB limit on incoming bodies |

## Production checklist

- [ ] Set `JWT_SECRET` (≥ 32 random bytes) from a secret store — with the `prod` profile the application does not start with the public default; rotate by deploying a new key.
- [ ] Set `ADMIN_PASSWORD`, `ALICE_PASSWORD` and `BOB_PASSWORD` (or remove the users from `app.security.users`): with the `prod` profile the application does not start with the public defaults.
- [ ] Replace the demo users with your identity provider.
- [ ] Serve only over HTTPS (TLS at the ingress/load balancer).
- [ ] Set `TRUST_FORWARDED_HEADER=true` only when a trusted proxy sets `X-Forwarded-For`.
- [ ] Restrict `/actuator/prometheus` to the monitoring network (it is public by default for local scraping).
- [ ] Run as the non-root user from the Dockerfile with a read-only root filesystem (see `k8s/deployment.yml`).
- [ ] Keep `WEBHOOK_ALLOW_PRIVATE_TARGETS=false` (it exists only for local tests).
- [ ] Set real `GITHUB_WEBHOOK_SECRET`, `STRIPE_WEBHOOK_SECRET` and partner secrets — with the `prod` profile the application does not start with the defaults.
- [ ] Encrypt endpoint secrets at rest (e.g. a KMS-backed JPA converter) if the database is shared.
