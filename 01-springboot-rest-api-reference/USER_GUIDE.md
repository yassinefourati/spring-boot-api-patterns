# User guide — 01 · REST API

This service manages a product catalogue, its stock, and user accounts, with a complete login system (sessions, password reset, e-mail verification). Base URL: `http://localhost:8081`.

**Two ways to read this guide**

- **New to APIs?** Read [Part 1 — Basics](#part-1--basics-read-this-first-if-you-are-new-to-apis), then follow the step-by-step
  scenarios in Part 2. Copy each command into a terminal as you go.
- **Developer?** Jump to Part 3, the reference: every endpoint, every input rule, every response and error, with an
  example for each case.

## Contents

1. [Part 1 — Basics](#part-1--basics-read-this-first-if-you-are-new-to-apis)
2. [Part 2 — Scenarios](#part-2--scenarios)
3. [Part 3 — Endpoint reference](#part-3--endpoint-reference)
4. [Part 4 — Errors and FAQ](#part-4--errors-and-faq)

## Part 1 — Basics (read this first if you are new to APIs)

### 1.1 What you need

| Tool | Why | Get it |
|---|---|---|
| Docker Desktop | Starts the service and its database with one command | docker.com |
| A terminal | To run the examples. macOS/Linux: the built-in terminal. Windows: **Git Bash** or **WSL** (the examples use bash syntax; PowerShell's `curl` behaves differently) | built in / git-scm.com |
| `curl` | Sends HTTP requests; every example in this guide uses it | built in on macOS/Linux, included in Git Bash |
| `jq` (optional) | Pretty-prints JSON and extracts values such as the token | jqlang.github.io/jq |


Prefer clicking to typing? Open **Swagger UI** at http://localhost:8081/swagger-ui.html: every endpoint is listed with a
**Try it out** button. Click **Authorize** first and paste your token (see 1.3).


### 1.2 Start the service

From this project's folder:

```bash
docker compose -f docker/docker-compose.yml up --build
```

Wait until the log shows `Started ...Application`. Check it is alive:

```bash
curl http://localhost:8081/actuator/health
# {"status":"UP","groups":["liveness","readiness"]}
```

Stop it with `Ctrl+C` (add `-d` to run it in the background, and `docker compose -f docker/docker-compose.yml down` to stop).

### 1.3 Log in and get a token

Almost every call needs a **token**: a long string that proves who you are. You get it by sending a username and
password once, then you attach it to every request in the `Authorization` header.

This project has its own user database, so you log in with `/api/v1/auth/login` (username **or** e-mail):

```bash
curl -s -X POST http://localhost:8081/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}'
```

Response `200`:

```json
{
  "accessToken": "eyJhbGciOiJIUzI1NiJ9…",
  "refreshToken": "eyJhbGciOiJIUzI1NiJ9…",
  "tokenType": "Bearer",
  "expiresAt": "2026-12-21T18:45:00Z",
  "user": { "id": "b1eebc99-…", "username": "alice", "email": "alice@reference.com", "roles": ["USER"], … }
}
```

- `accessToken` (15 minutes) goes in every request: `-H "Authorization: Bearer <accessToken>"`.
- `refreshToken` (7 days) gets you a new pair without typing the password again (see *Refresh*). Each refresh token
  works **once**, and only for *Refresh* and *Logout*: sent as `Authorization: Bearer` it gets `401`.

Save them in variables:

```bash
login() { curl -s -X POST http://localhost:8081/api/v1/auth/login -H 'Content-Type: application/json' \
  -d "{\"username\":\"$1\",\"password\":\"$2\"}"; }
TOKEN=$(login alice 'Alice@123!' | jq -r .accessToken)
MANAGER=$(login manager 'Manager@123!' | jq -r .accessToken)
ADMIN=$(login admin 'Admin@123!' | jq -r .accessToken)
```

The token is valid for **15 minutes**. When it expires you get `401` — just log in again.

**Who can do what** — every user has one or more **roles**. In the reference sections below, "Who" says which role an
endpoint needs:

| User | Password | Role | Can do |
|---|---|---|---|
| `admin` | `Admin@123!` | ADMIN | Everything |
| `manager` | `Manager@123!` | MANAGER | Create/update products, manage stock and attachments |
| `alice` | `Alice@123!` | USER | Read products, manage own profile |
| `bob` | `Bob@123!` | USER | Same as alice |
| `viewer` | `Admin@123!` | READONLY | Inactive on purpose: login is refused (use it to see the "account disabled" case) |

Reading the product catalogue needs **no login at all**.

### 1.4 Reading a response

Every response has a **status code** (a number) and usually a **JSON body**.

| Code | Meaning | What to do |
|---|---|---|
| `200 OK` | Worked; the body has the result | — |
| `201 Created` | Something new was created; the `Location` header has its URL | Keep the `id` from the body |
| `202 Accepted` | Accepted for processing in the background | Check the result later (the reference says how) |
| `204 No Content` | Worked; nothing to return (typical for delete) | — |
| `400 Bad Request` | Your input is wrong (missing field, bad format) | Read `errors` in the body: it lists each wrong field |
| `401 Unauthorized` | No token, wrong/expired token, or wrong password | Log in again; check the `Authorization: Bearer …` header |
| `403 Forbidden` | Valid token, but your role is not allowed | Use an account with the right role |
| `404 Not Found` | That id/path does not exist (or is not yours) | Check the id |
| `409 Conflict` | Clashes with existing data (duplicate, changed by someone else, wrong state) | Read `detail`; reload and retry if it was a concurrent change |
| `413 Content Too Large` | Body/file too big | Send less |
| `415 Unsupported Media Type` | Wrong `Content-Type` or file type | Use the type the endpoint expects |
| `422 Unprocessable Content` | Input is well-formed but breaks a business rule | Read `detail` / `errorCode` |
| `429 Too Many Requests` | Rate limit hit | Wait the seconds in the `Retry-After` header |
| `500 Internal Server Error` | Bug or outage on the server | Retry later; give the `traceId` to support |
| `503 Service Unavailable` | A dependency (broker, scanner, storage) is down | Retry later |

**Error body** — every error looks like this (standard "Problem Details" format, RFC 9457):

```json
{
  "type": "https://api.reference.com/errors/validation-error",
  "title": "Validation Failed",
  "status": 400,
  "detail": "One or more fields are invalid",
  "instance": "/api/…",
  "errors": { "email": "must be a well-formed email address" },
  "timestamp": "2026-12-21T18:30:00Z",
  "traceId": "6f1c…"
}
```

`title` and `detail` are for humans, `type` (and `errorCode` where present) are stable for programs, `errors` appears
only for validation problems, `traceId` identifies the request in the server logs.

### 1.5 Limits that apply to everyone

| Limit | Value | Response when exceeded |
|---|---|---|
| Login attempts | 5 per minute per client | `429` + `Retry-After` |
| All other calls | 100 per minute per client | `429` + `Retry-After` |
| Token lifetime | 15 minutes | `401` |

Every response also carries `X-RateLimit-Remaining` so you can see how many calls you have left this minute.


## Part 2 — Scenarios

Each scenario is a complete story. Run the commands in order (they reuse the `$TOKEN`, `$MANAGER`, `$ADMIN` variables from 1.3).

### Scenario A — Browse the catalogue without an account

```bash
# First page (20 newest products)
curl -s http://localhost:8081/api/v1/products | jq .

# Electronics between 10 and 500, in stock, cheapest first, 5 per page
curl -s 'http://localhost:8081/api/v1/products?category=Electronics&minPrice=10&maxPrice=500&inStock=true&sortBy=price&sortDir=asc&size=5' | jq .

# Free-text search (name, description)
curl -s 'http://localhost:8081/api/v1/products/search?q=laptop' | jq .

# One product by its SKU
curl -s http://localhost:8081/api/v1/products/sku/LAPTOP-001 | jq .
```

Lists come back as a page: `content` (the items), `page`, `size`, `totalElements`, `totalPages`, `first`, `last`.
To get page 2 add `&page=1` (pages start at 0).

### Scenario B — A manager adds a product and keeps stock up to date

```bash
# 1. Create (note the id in the response)
PID=$(curl -s -X POST http://localhost:8081/api/v1/products -H "Authorization: Bearer $MANAGER" \
  -H 'Content-Type: application/json' \
  -d '{"sku":"KB-001","name":"Mechanical Keyboard","price":89.90,"stockQuantity":20,"category":"Electronics","tags":["keyboard","usb"]}' \
  | jq -r .id)

# 2. Change only the price (PATCH = send just what changes)
curl -s -X PATCH http://localhost:8081/api/v1/products/$PID -H "Authorization: Bearer $MANAGER" \
  -H 'Content-Type: application/json' -d '{"price":79.90}' | jq .price

# 3. A delivery of 30 arrives
curl -s -X PATCH http://localhost:8081/api/v1/products/$PID/stock/adjust -H "Authorization: Bearer $MANAGER" \
  -H 'Content-Type: application/json' -d '{"quantity":30,"reason":"Supplier delivery #4411","type":"RESTOCK"}' | jq .

# 4. 3 are damaged
curl -s -X PATCH http://localhost:8081/api/v1/products/$PID/stock/adjust -H "Authorization: Bearer $MANAGER" \
  -H 'Content-Type: application/json' -d '{"quantity":-3,"reason":"Damaged in warehouse"}' | jq .

# 5. Is it running low?
curl -s http://localhost:8081/api/v1/products/$PID/stock -H "Authorization: Bearer $MANAGER" | jq .
```

### Scenario C — An order reserves stock, then is cancelled

```bash
curl -s -X POST "http://localhost:8081/api/v1/products/$PID/stock/reserve?quantity=5&orderId=ORD-1001" -H "Authorization: Bearer $MANAGER" | jq .
# → {"status":"RESERVED","reserved":5,"remaining":42,…}

curl -s -X POST "http://localhost:8081/api/v1/products/$PID/stock/release?quantity=5&orderId=ORD-1001" -H "Authorization: Bearer $MANAGER" | jq .
# → {"status":"RELEASED","released":5,"currentStock":47,…}
```

Asking for more than is available returns `422 insufficient-stock` with `requested` and `available` — nothing is reserved.

### Scenario D — Keep a session alive, then log out

```bash
R=$(curl -s -X POST http://localhost:8081/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}')
REFRESH=$(echo "$R" | jq -r .refreshToken)

# 15 minutes later: get a new pair (the old refresh token stops working)
R=$(curl -s -X POST http://localhost:8081/api/v1/auth/refresh -H 'Content-Type: application/json' \
  -d "{\"refreshToken\":\"$REFRESH\"}")
TOKEN=$(echo "$R" | jq -r .accessToken); REFRESH=$(echo "$R" | jq -r .refreshToken)

# Log out this device
curl -s -X POST http://localhost:8081/api/v1/auth/logout -H 'Content-Type: application/json' -d "{\"refreshToken\":\"$REFRESH\"}"

# Or log out everywhere (phone, laptop, …)
curl -s -X POST http://localhost:8081/api/v1/auth/logout-all -H "Authorization: Bearer $TOKEN"
```

**Security note**: if an old refresh token is ever used again, the service assumes it was stolen and ends **all**
sessions of that user (`422`, `errorCode: TOKEN_REUSE`). Always keep only the newest refresh token.

### Scenario E — Forgot my password

```bash
# 1. Ask for a reset link (always answers 200, even for unknown e-mails, so nobody can probe which e-mails exist)
curl -s -X POST 'http://localhost:8081/api/v1/auth/forgot-password?email=alice@reference.com'

# 2. Locally no e-mail is sent: the link is printed in the application log, e.g.
#    .../reset-password?token=Xk3…   (valid 30 minutes, single use)

# 3. Set the new password with that token
curl -s -X POST http://localhost:8081/api/v1/auth/reset-password -H 'Content-Type: application/json' \
  -d '{"token":"Xk3…","newPassword":"NewPass@2026"}'
```

Resetting the password also logs the user out everywhere.

### Scenario F — Manage my own profile

```bash
curl -s http://localhost:8081/api/v1/users/me -H "Authorization: Bearer $TOKEN" | jq .
ME=$(curl -s http://localhost:8081/api/v1/users/me -H "Authorization: Bearer $TOKEN" | jq -r .id)

curl -s -X PATCH http://localhost:8081/api/v1/users/$ME -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"firstName":"Alice","phone":"+14165550100"}' | jq .

curl -s -o /dev/null -w '%{http_code}\n' -X PATCH http://localhost:8081/api/v1/users/me/password -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"currentPassword":"Alice@123!","newPassword":"Alice@2026!","confirmPassword":"Alice@2026!"}'
# 204 — all sessions were ended, log in again with the new password
```

### Scenario G — Admin: onboard, suspend and audit a user

```bash
NEW_USER=$(curl -s -X POST http://localhost:8081/api/v1/users -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' \
  -d '{"username":"carol","email":"carol@example.com","password":"Carol@1234","firstName":"Carol"}' | jq -r .id)

curl -s -X POST http://localhost:8081/api/v1/users/$NEW_USER/deactivate -H "Authorization: Bearer $ADMIN"   # carol can no longer log in
curl -s -X POST http://localhost:8081/api/v1/users/$NEW_USER/activate   -H "Authorization: Bearer $ADMIN"
curl -s -X POST http://localhost:8081/api/v1/admin/users/$NEW_USER/force-logout -H "Authorization: Bearer $ADMIN"   # suspected compromise
curl -s "http://localhost:8081/api/v1/admin/audit/User/$NEW_USER" -H "Authorization: Bearer $ADMIN" | jq .    # every change, before/after
```

### Scenario H — Attach a datasheet to a product

```bash
curl -s -X POST http://localhost:8081/api/v1/products/$PID/attachments -H "Authorization: Bearer $MANAGER" \
  -F file=@datasheet.pdf | jq .
curl -s http://localhost:8081/api/v1/products/$PID/attachments -H "Authorization: Bearer $TOKEN" | jq .
curl -s -OJ http://localhost:8081/api/v1/files/<fileId> -H "Authorization: Bearer $TOKEN"
```

---

## Part 3 — Endpoint reference

Conventions: **Who** = role needed ("public" = no token). Request fields not marked *required* are optional.
All bodies are JSON unless stated (`Content-Type: application/json`).

### Authentication

#### `POST /api/v1/auth/login` — log in
**Who**: public (rate limited 5/min per client).

| Field | Required | Rules |
|---|---|---|
| `username` | yes | username **or** e-mail, max 255 |
| `password` | yes | max 128 |

| Status | When |
|---|---|
| `200` | Success → `accessToken`, `refreshToken`, `tokenType`, `expiresAt`, `user` |
| `400 validation-error` | Field missing/blank |
| `401 authentication-failed` | Wrong username/e-mail or password (the 5th failure in a row locks the account) |
| `401 account-locked` | 5 failed attempts → locked for 15 minutes |
| `401 account-disabled` | Account deactivated by an admin (try `viewer`) |
| `429` | More than 5 login calls per minute from your client |

Use cases: log in with username · log in with e-mail (`"username":"alice@reference.com"`) · see lockout (6 wrong
passwords) · see disabled account (`viewer` / `Admin@123!`). A user may hold 5 active sessions; logging in a 6th time
ends the older ones.

#### `POST /api/v1/auth/refresh` — get a new token pair
**Who**: public. Body: `{"refreshToken":"…"}` (required).

| Status | When |
|---|---|
| `200` | New `accessToken` + new `refreshToken`; the one you sent is now dead |
| `400` | `refreshToken` missing |
| `422 TOKEN_NOT_FOUND` | Unknown or malformed token |
| `422 TOKEN_REUSE` | Token already used once → all sessions of the user are ended |
| `422 TOKEN_EXPIRED` | Older than 7 days → log in again |
| `422 ACCOUNT_UNAVAILABLE` | User was deactivated or locked meanwhile |

#### `POST /api/v1/auth/logout` — end this session
**Who**: public. Body: `{"refreshToken":"…"}`. Always `200 {"message":"Logged out"}` (unknown tokens are ignored).
The access token keeps working until it expires (max 15 min) — discard it on the client.

#### `POST /api/v1/auth/logout-all` — end every session of me
**Who**: any logged-in user. `200 {"message":"All sessions revoked"}` · `401` without token.

#### `POST /api/v1/auth/forgot-password?email=…` — request a reset link
**Who**: public. `email` query parameter, must be a valid address (`400` otherwise). Always `200` — whether or not the
address exists — so the endpoint cannot be used to find accounts. Requesting again invalidates earlier links.

#### `POST /api/v1/auth/reset-password` — set a new password with the link token
**Who**: public.

| Field | Required | Rules |
|---|---|---|
| `token` | yes | from the e-mail link |
| `newPassword` | yes | 8–128 chars with upper case, lower case, digit and one of `@$!%*?&` |

`200` done (all sessions ended) · `400` password rules · `422 TOKEN_INVALID` unknown, expired (30 min) or already used.

#### `GET /api/v1/auth/verify-email?token=…` — confirm my e-mail address
**Who**: public (the link from the verification e-mail). `200` verified · `422 TOKEN_INVALID` unknown/expired (24 h)/already used.

#### `POST /api/v1/auth/resend-verification` — send the verification e-mail again
**Who**: logged-in user. `200` sent · `422 ALREADY_VERIFIED`.

### Products (v1)

Product fields returned: `id`, `sku`, `name`, `description`, `price`, `stockQuantity`, `inStock`, `category`, `tags`,
`active`, `createdAt`, `updatedAt`, `version`.

#### `GET /api/v1/products` — list, filter, sort, page
**Who**: public.

| Query param | Default | Rules / meaning |
|---|---|---|
| `category` | — | exact category |
| `minPrice`, `maxPrice` | — | ≥ 0; `minPrice` must not exceed `maxPrice` (else `400`) |
| `inStock` | — | `true` = only stock > 0 |
| `active` | — | `true`/`false` |
| `search` | — | text in name/description, max 255 |
| `page` | `0` | first page is 0 |
| `size` | `20` | clamped to 1–100 |
| `sortBy` | `createdAt` | one of `createdAt`, `name`, `price`, `stockQuantity`, `sku`, `category` (else `422 INVALID_SORT`) |
| `sortDir` | `desc` | `asc` or `desc` |

`200` page object · `400` bad number/price range · `422 INVALID_SORT`.

#### `GET /api/v1/products/{id}` and `GET /api/v1/products/sku/{sku}`
**Who**: public. `200` product · `404 not-found` (`resourceType`, `resourceId` in body) · `400` if `{id}` is not a UUID.

#### `GET /api/v1/products/search?q=…&limit=10`
**Who**: public. `q` required (`400 missing-parameter`), `limit` clamped to 1–50. Returns a plain array (no paging).

#### `POST /api/v1/products` — create
**Who**: ADMIN or MANAGER.

| Field | Required | Rules |
|---|---|---|
| `sku` | yes | 1–100 chars, `A-Z`, `0-9`, `-` only, unique |
| `name` | yes | 2–255 |
| `description` | no | max 5000 |
| `price` | yes | > 0 and ≤ 9,999,999.99 |
| `stockQuantity` | yes | ≥ 0 |
| `category` | no | max 100 |
| `tags` | no | max 20 tags, each max 50 |

| Status | When |
|---|---|
| `201` | Created; `Location: /api/v1/products/{id}` |
| `400 validation-error` | Field rules (all broken fields listed in `errors`) |
| `400 malformed-request` | Body is not valid JSON |
| `401` / `403` | No token / role is USER |
| `409 conflict` | SKU already exists (`field: "sku"`, `value`) |

#### `PUT /api/v1/products/{id}` and `PATCH /api/v1/products/{id}` — update
**Who**: ADMIN or MANAGER. Same fields as create except `sku` (it cannot change), plus `active`. Both verbs apply only
the fields you send and leave the others untouched (PUT is kept for clients that prefer it). Rules as for create.
`200` updated · `400` · `404` · `409 concurrent-modification` (someone changed it at the same moment — reload, retry).

Use cases: change price · rename · move category · hide from catalogue (`"active":false`) · replace tags.

#### `DELETE /api/v1/products/{id}`
**Who**: ADMIN. `204` · `404` · `403` for MANAGER.

#### `POST /api/v1/products/bulk` — create many
**Who**: ADMIN or MANAGER. Body: JSON array of create objects (max 100). `207 Multi-Status` with
`{total, succeeded, failed, results}` · `422 BULK_LIMIT_EXCEEDED` if more than 100 items · `400` if any item breaks a
field rule (keys in `errors` carry the item index, e.g. `[1].sku`) · `409` if a SKU already exists. The batch is one transaction: either every product is created or none.

#### `DELETE /api/v1/products/bulk` — delete many
**Who**: ADMIN. Body: JSON array of ids. `204`.

### Products (v2)

`GET /api/v2/products` and `GET /api/v2/products/{id}` — same filters and rules as v1 (`sortBy` without `category`),
public. The representation groups fields:

```json
{ "id": "…", "sku": "KB-001", "name": "Mechanical Keyboard", "category": "Electronics", "tags": ["keyboard"],
  "pricing": { "amount": 79.90, "currency": "USD" },
  "inventory": { "quantity": 47, "inStock": true, "lowStock": false },
  "active": true, "createdAt": "…", "updatedAt": "…" }
```

Every `/api/v1` response carries the header `API-Version: 1`, every `/api/v2` response `API-Version: 2`.

### Stock

All under `/api/v1/products/{id}/stock`. **Who**: ADMIN or MANAGER.

| Endpoint | Input | Success | Errors |
|---|---|---|---|
| `GET` | — | `200 {productId, sku, quantity, inStock, lowStock, threshold:10}` | `404` |
| `PATCH /adjust` | body `{quantity (required, ≠0; + adds, − removes), reason (required, ≤500), type (default ADJUSTMENT)}` | `200 {previousStock, adjustment, currentStock, type, reason, lowStock}` | `400` fields · `404` · `422 invalid-operation` quantity 0 · `422 insufficient-stock` result would be < 0 · `409` concurrent change |
| `POST /reserve?quantity=&orderId=` | `quantity` > 0, `orderId` not blank | `200 {reserved, remaining, status:"RESERVED"}` | `400` · `404` · `422 insufficient-stock` (`requested`, `available`) |
| `POST /release?quantity=&orderId=` | same | `200 {released, currentStock, status:"RELEASED"}` | `400` · `404` |

`lowStock` is `true` when 10 or fewer units are left.

### Attachments

| Endpoint | Who | Notes |
|---|---|---|
| `POST /api/v1/products/{id}/attachments` (multipart, part `file`) | ADMIN, MANAGER | Allowed: JPEG, PNG, GIF, WebP, PDF, CSV, plain text — checked from the file **content**; max 50 MB. `201` with `{id, name, contentType, size, uploadedAt, downloadUrl}` · `422 EMPTY_FILE` · `422 UNSUPPORTED_TYPE` · `422 FILE_TOO_LARGE` · `404` product |
| `GET /api/v1/products/{id}/attachments` | logged in | list |
| `GET /api/v1/files/{fileId}` | logged in | download (as attachment) · `404` |
| `DELETE /api/v1/files/{fileId}` | ADMIN | `204` · `404` |

### Users

User fields returned: `id`, `username`, `email`, `firstName`, `lastName`, `fullName`, `phone`, `active`, `verified`,
`roles`, `lastLoginAt`, `createdAt`, `updatedAt`. Passwords are never returned.

| Endpoint | Who | Input | Success | Errors |
|---|---|---|---|---|
| `GET /api/v1/users/me` | logged in | — | `200` my profile | `401` |
| `GET /api/v1/users` | ADMIN | `page`, `size` (≤50), `sortBy` (`createdAt`,`username`,`email`,`lastLoginAt`), `sortDir` | `200` page | `422 INVALID_SORT` |
| `GET /api/v1/users/{id}` | ADMIN or that user | — | `200` | `403` someone else's id · `404` |
| `PUT` / `PATCH /api/v1/users/{id}` | ADMIN or that user | `email` (valid), `firstName`, `lastName` (≤100), `phone` (E.164, e.g. `+14165550100`) | `200` | `400` · `403` · `404` · `409` e-mail taken |
| `PATCH /api/v1/users/me/password` | logged in | `currentPassword`, `newPassword` (strong, see reset), `confirmPassword` — all required | `204`, all sessions ended | `400` rules · `422 PASSWORD_MISMATCH` · `422 WRONG_PASSWORD` · `422 PASSWORD_REUSE` (same as current) |
| `POST /api/v1/users` | ADMIN | `username` (3–50, letters/digits/`_`/`-`), `email`, `password` (strong) required; `firstName`, `lastName`, `phone` | `201` + `Location` (role USER) | `400` · `409` username or e-mail taken (`field`) |
| `POST /api/v1/users/{id}/activate` | ADMIN | — | `200 {status:"ACTIVE"}` | `404` · `422` already active |
| `POST /api/v1/users/{id}/deactivate` | ADMIN | — | `200 {status:"INACTIVE"}` (user can no longer log in) | `404` · `422` already inactive · `422` admin accounts cannot be deactivated |
| `DELETE /api/v1/users/{id}` | ADMIN | — | `204` | `404` · `422` admin accounts cannot be deleted |

### Admin

All **ADMIN** only.

| Endpoint | Purpose | Response |
|---|---|---|
| `GET /api/v1/admin/stats` | Health of the system | `{jvm:{heapUsedMb, heapMaxMb, threads, uptimeMs}, database:{users, activeUsers, products, activeSessions, lockedAccounts, auditEntries}}` |
| `GET /api/v1/admin/users/search?q=&page=&size=` | Find users by username prefix or exact e-mail | page of users |
| `POST /api/v1/admin/users/{id}/force-logout` | End every session of a user (compromised account) | `{userId, action:"FORCE_LOGOUT"}` · `404` |
| `GET /api/v1/admin/audit?entityType=&action=&performedBy=&page=&size=` | Audit trail, newest first (size ≤ 200) | `{content:[{entity_type, entity_id, action, performed_by, performed_at, ip_address, request_id}], page, size, totalElements, totalPages}` |
| `GET /api/v1/admin/audit/{entityType}/{entityId}` | Full history of one record with before/after JSON | array, oldest first |

Entity types in the audit log: `Product`, `User`. Secrets (password hashes, tokens) are redacted from snapshots.

---

## Part 4 — Errors and FAQ

### Error codes you can meet

| HTTP | `type` ends with / `errorCode` | Meaning |
|---|---|---|
| 400 | `validation-error` | One or more fields break a rule; see `errors` |
| 400 | `malformed-request` | Body is not valid JSON or has a wrong type (e.g. text for a number) |
| 400 | `missing-parameter`, `invalid-parameter` | Query parameter missing / wrong type (e.g. id not a UUID) |
| 401 | `unauthorized` | No token, invalid/expired token, or a refresh token sent as access token |
| 401 | `authentication-failed`, `account-locked`, `account-disabled` | Login problems |
| 403 | `forbidden` | Your role cannot do this |
| 404 | `not-found`, `route-not-found` | Unknown id / unknown URL |
| 405 | `method-not-allowed` | e.g. `DELETE` on a list URL |
| 409 | `conflict` | Duplicate SKU / username / e-mail (`field`, `value`) |
| 409 | `concurrent-modification` | Someone else changed the record at the same time |
| 413 | `file-too-large` | Upload over the server limit |
| 415 | `unsupported-media-type` | Wrong `Content-Type` |
| 422 | `business-rule-violation` + `errorCode` | `INVALID_SORT`, `TOKEN_*`, `PASSWORD_*`, `WRONG_PASSWORD`, `ALREADY_VERIFIED`, `EMPTY_FILE`, `UNSUPPORTED_TYPE`, `FILE_TOO_LARGE` |
| 422 | `insufficient-stock` | Not enough units (`requested`, `available`) |
| 422 | `invalid-operation` | e.g. zero stock adjustment, deactivating an admin |
| 429 | `rate-limit-exceeded` | Wait `Retry-After` seconds |
| 500 | `internal-error` | Give `traceId` to support |

### FAQ

**I get 401 although I just logged in.** Check the header is exactly `Authorization: Bearer <token>` (one space, no
quotes). Tokens last 15 minutes. If you changed your password, all older tokens' sessions ended — log in again.

**My login is "locked".** 5 wrong passwords lock the account for 15 minutes. Wait, or an admin can set a new password
for you through the reset flow.

**Why does PATCH ignore a field I set to `null`?** PATCH only applies fields that have a value; to clear a text field send an empty string where allowed.

**How do I page through everything?** Increase `page` until the response has `"last": true`.

**Where do e-mails go in local development?** They are written to the application log (search for `reset-password?token=` or `verify-email?token=`).

**Can I use e-mail instead of username to log in?** Yes, both work in the `username` field.

