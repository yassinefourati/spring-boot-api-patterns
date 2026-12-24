# Security — REST API

## Authentication in this project

Unlike projects 02–10 (simple token endpoint), this service owns its users:

| Feature | Behaviour |
|---|---|
| Login | `POST /api/v1/auth/login` with username **or** e-mail; BCrypt (cost 12) |
| Tokens | Access 15 min (JWT, roles inside), refresh 7 days (single use; only its SHA-256 fingerprint is stored, as for reset and verification tokens) |
| Rotation | Every refresh returns a new refresh token; the previous one is revoked |
| Separate use | Tokens carry a `type` claim; the API accepts only `access`, so a refresh token cannot be used as a bearer token |
| Reuse detection | A revoked refresh token presented again revokes all of the user's tokens |
| Lockout | 5 wrong passwords → locked 15 minutes (401 with Problem Details type `…/account-locked`) |
| Password reset | Single-use token, 30 minutes, previous unused tokens invalidated; same response for unknown e-mails |
| E-mail verification | Token valid 24 hours; resend for the signed-in user |
| Logout everywhere | `POST /api/v1/auth/logout-all`; admins can force it with `POST /api/v1/admin/users/{id}/force-logout` |

## Authorization matrix

| Endpoint | Rule |
|---|---|
| `GET /api/v1/products/**`, `GET /api/v2/products/**`, auth endpoints | public |
| Product create/update, stock | ADMIN or MANAGER |
| Product delete | ADMIN |
| `/api/v1/users/{id}` read/update | the user themself (`@userSecurity.isSelf`) or ADMIN |
| User create/delete/activate/deactivate, `/api/v1/admin/**` | ADMIN |

CORS: only the origins in `CORS_ORIGINS`.

## Built-in protections

| Concern | What the service does |
|---|---|
| Brute force on login | 5 attempts per minute per client (**429** with `Retry-After`) and account lockout after 5 failures |
| API abuse | 100 requests per minute per client (Bucket4j), **429** beyond |
| Client IP spoofing | `X-Forwarded-For` is ignored unless `TRUST_FORWARDED_HEADER=true` |
| Input validation | Bean Validation on every request body and parameter → **400** with a field → message map |
| Error leakage | Problem Details (RFC 9457) everywhere; stack traces never leave the server; 500s carry an `errorId` to find the log line |
| Security headers | CSP, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `frame-ancestors 'none'` |
| Sessions / CSRF | Stateless (no cookies), so CSRF tokens are not needed |
| SQL injection | JPA / parameterised queries only |
| Secrets | Read from environment variables; nothing secret is logged |

## Production checklist

- [ ] Set `JWT_SECRET` (≥ 32 random bytes) from a secret store — with the `prod` profile the application does not start with the public default; rotate by deploying a new key.
- [ ] Set `ADMIN_PASSWORD`: with the `prod` profile the application does not start while `admin` has the demo password, and deactivates the other demo users that still have theirs.
- [ ] Replace the demo users with your identity provider.
- [ ] Serve only over HTTPS (TLS at the ingress/load balancer).
- [ ] Set `TRUST_FORWARDED_HEADER=true` only when a trusted proxy sets `X-Forwarded-For`.
- [ ] Restrict `/actuator/prometheus` to the monitoring network (it is public by default for local scraping).
- [ ] Run as the non-root user from the Dockerfile with a read-only root filesystem (see `k8s/deployment.yml`).
- [ ] Enable real e-mail (`app.mail.enabled=true` + SMTP settings) for verification and reset links; set `APP_BASE_URL`.
- [ ] Use Redis with authentication/TLS (`REDIS_PASSWORD`).
- [ ] Store attachments in object storage (see project 10) instead of the local disk.
