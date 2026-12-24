# 01 · REST API

Hexagonal REST service: products, stock, users, full authentication lifecycle (refresh rotation, lockout, e-mail verification, password reset), versioning and attachments.

Part of the [Spring API reference collection](../README.md) — Java 21, Spring Boot 4.2, PostgreSQL + Flyway,
JWT security, Problem Details errors, OpenAPI, Micrometer/Prometheus, Testcontainers, Docker and Kubernetes.

## What it shows

- **Hexagonal architecture**: domain (models, exceptions) ← application (use cases, ports) ← adapters (web, persistence, mail, storage)
- **Products**: CRUD, partial update (PATCH), search and filtering with a sort whitelist, bulk create/delete, optimistic locking, soft delete, tags and JSON metadata
- **Stock**: adjust with reason, reserve/release for orders, low-stock flag; `422 insufficient-stock` with requested/available
- **Users**: admin management, self-service profile and password change, activation/deactivation
- **Auth lifecycle**: login by username or e-mail, 15-minute access token + 7-day refresh token with **rotation and reuse detection** (a reused refresh token revokes the whole family), logout / logout-all, **account lockout** after 5 failures for 15 minutes, **e-mail verification**, **forgot/reset password** with single-use tokens and no account enumeration
- **API versioning**: `/api/v1` and `/api/v2/products` (different representation), `API-Version` response header
- **Attachments**: upload files to a product (type detected from content, allow-list, size limit)
- **Rate limiting** (Bucket4j): login 5/min, bulk 10/min, API 100/min per client, `429` with `Retry-After`
- **Caching** with Redis (or in-memory with `CACHE_TYPE=simple`)
- **Audit log** of every change (old/new values, actor, IP, request id, secrets redacted)
- **Problem Details** (RFC 9457) for every error, **OpenAPI** with examples, **metrics** for logins, failures, token refreshes and theft detection

## Quick start

```bash
docker compose -f docker/docker-compose.yml up --build      # app + postgres + redis
```

| What | URL |
|---|---|
| API | http://localhost:8081/api/v1 |
| Swagger UI | http://localhost:8081/swagger-ui.html |
| OpenAPI JSON | http://localhost:8081/api-docs |

Log in with `POST /api/v1/auth/login`.

| User | Password | Role |
|---|---|---|
| `admin` | `Admin@123!` | ADMIN |
| `manager` | `Manager@123!` | MANAGER |
| `alice` | `Alice@123!` | USER |
| `bob` | `Bob@123!` | USER |
| `viewer` | `Admin@123!` | READONLY (inactive — login is refused, used to test deactivation) |

Seeded by `V5__seed_data.sql`. Local use only.

## API

### Endpoints

| Area | Endpoints | Who |
|---|---|---|
| Auth | `POST /api/v1/auth/login`, `/refresh`, `/logout`, `/logout-all`, `/forgot-password`, `/reset-password`, `GET /verify-email`, `POST /resend-verification` | public (logout-all/resend: authenticated) |
| Products (read) | `GET /api/v1/products`, `/{id}`, `/sku/{sku}`, `/search` · `GET /api/v2/products`, `/{id}` | public |
| Products (write) | `POST /api/v1/products`, `/bulk` · `PUT/PATCH /{id}` | ADMIN, MANAGER |
| Products (delete) | `DELETE /api/v1/products/{id}`, `/bulk` | ADMIN |
| Stock | `GET /api/v1/products/{id}/stock` · `PATCH /adjust` · `POST /reserve`, `/release` | ADMIN, MANAGER |
| Attachments | `POST/GET /api/v1/products/{id}/attachments` · `GET/DELETE /api/v1/files/{fileId}` | authenticated |
| Users | `GET /api/v1/users/me`, `PATCH /me/password` · `GET/PUT/PATCH /{id}` (self or ADMIN) · `POST`, `DELETE`, `/{id}/activate`, `/{id}/deactivate` | ADMIN |
| Admin | `GET /api/v1/admin/stats`, `/users/search`, `/audit`, `/audit/{type}/{id}` · `POST /users/{id}/force-logout` | ADMIN |

### Examples

```bash
TOKEN=$(curl -s -X POST http://localhost:8081/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}' | jq -r .accessToken)
ADMIN=$(curl -s -X POST http://localhost:8081/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"Admin@123!"}' | jq -r .accessToken)
```

```bash
# Create a product (MANAGER/ADMIN)
curl -s -X POST http://localhost:8081/api/v1/products -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' \
  -d '{"sku":"KB-001","name":"Keyboard","price":49.90,"stockQuantity":25,"category":"Electronics"}' -i

# Search with paging and sorting
curl -s 'http://localhost:8081/api/v1/products?category=Electronics&minPrice=10&page=0&size=10&sortBy=price&sortDir=asc'

# Refresh (the old refresh token becomes invalid; reusing it revokes every session of the user)
curl -s -X POST http://localhost:8081/api/v1/auth/refresh -H 'Content-Type: application/json' -d '{"refreshToken":"<refresh>"}'
```

Validation error example (400):

```json
{ "type": "https://api.reference.com/errors/validation-error", "title": "Validation Failed", "status": 400,
  "detail": "Request validation failed", "instance": "/api/v1/products",
  "errors": { "price": "must be greater than 0", "sku": "must not be blank" }, "timestamp": "…", "traceId": "…" }
```

## Project layout

`src/main/java/com/reference/...`: domain/ (models, exceptions) · application/ (use cases, ports, services) · infrastructure/adapter/in/web (controllers, DTOs, advice) · infrastructure/adapter/out (persistence, mail, audit, storage) · infrastructure/security, config, metrics

## Tests

```bash
mvn test      # unit tests
mvn verify    # + integration tests, needs Docker
```

Unit: AuthService (login, lockout, rotation, reuse detection, reset), JWT filter, stock and user services. Integration (Testcontainers PostgreSQL + Redis): auth flow end to end incl. rate limiting, product CRUD/validation/problem details.

## More documentation

| Document | Contents |
|---|---|
| [**User guide**](USER_GUIDE.md) | Step-by-step scenarios for beginners and a full reference of every endpoint, input rule, response and error |
| [Architecture](docs/ARCHITECTURE.md) | Components, sequence diagram, design decisions |
| [Security](docs/SECURITY.md) | Authentication, authorization matrix, threats and mitigations, production checklist |
| [Deployment](docs/DEPLOYMENT.md) | Docker, Compose, Kubernetes, configuration reference, health and metrics |
| [Troubleshooting](docs/TROUBLESHOOTING.md) | Symptoms, causes and fixes |
| Swagger UI | http://localhost:8081/swagger-ui.html (when running) |
