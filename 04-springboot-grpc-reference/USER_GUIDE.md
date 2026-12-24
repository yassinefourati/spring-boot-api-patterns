# User guide — 04 · gRPC Service

A product catalogue served over **gRPC** on `localhost:9095`. The HTTP port `8084` is only used to get a token, for health checks and metrics.

**Two ways to read this guide**

- **New to APIs?** Read [Part 1 — Basics](#part-1--basics-read-this-first-if-you-are-new-to-apis), then follow the step-by-step
  scenarios in Part 2. Copy each command into a terminal as you go.
- **Developer?** Jump to Part 3, the reference: every endpoint, every input rule, every response and error, with an
  example for each case.

## Contents

1. [Part 1 — Basics](#part-1--basics-read-this-first-if-you-are-new-to-apis)
2. [Part 2 — How gRPC calls look](#part-2--how-grpc-calls-look)
3. [Part 3 — Scenarios](#part-3--scenarios)
4. [Part 4 — RPC reference](#part-4--rpc-reference)
5. [Part 5 — Status codes and FAQ](#part-5--status-codes-and-faq)

## Part 1 — Basics (read this first if you are new to APIs)

### 1.1 What you need

| Tool | Why | Get it |
|---|---|---|
| Docker Desktop | Starts the service and its database with one command | docker.com |
| A terminal | To run the examples. macOS/Linux: the built-in terminal. Windows: **Git Bash** or **WSL** (the examples use bash syntax; PowerShell's `curl` behaves differently) | built in / git-scm.com |
| `curl` | Sends HTTP requests; every example in this guide uses it | built in on macOS/Linux, included in Git Bash |
| `jq` (optional) | Pretty-prints JSON and extracts values such as the token | jqlang.github.io/jq |
| `grpcurl` | The `curl` of gRPC; used in every example | github.com/fullstorydev/grpcurl (`brew install grpcurl`) |
| Postman or Kreya (optional) | Graphical gRPC clients; use *server reflection* to load the methods | postman.com / kreya.app |

Prefer clicking to typing? Open **Swagger UI** at http://localhost:8084/swagger-ui.html: every endpoint is listed with a
**Try it out** button. Click **Authorize** first and paste your token (see 1.3).


### 1.2 Start the service

From this project's folder:

```bash
docker compose -f docker/docker-compose.yml up --build
```

Wait until the log shows `Started ...Application`. Check it is alive:

```bash
curl http://localhost:8084/actuator/health
# {"status":"UP"}
```

Stop it with `Ctrl+C` (add `-d` to run it in the background, and `docker compose -f docker/docker-compose.yml down` to stop).

### 1.3 Log in and get a token

Almost every call needs a **token**: a long string that proves who you are. You get it by sending a username and
password once, then you attach it to every request in the `Authorization` header.

```bash
curl -s -X POST http://localhost:8084/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}'
```

Response `200`:

```json
{ "accessToken": "eyJhbGciOiJIUzI1NiJ9…", "tokenType": "Bearer", "expiresAt": "2026-12-21T18:45:00Z" }
```

Save it in a variable so the other examples can use it (one for a normal user, one for an admin):

```bash
TOKEN=$(curl -s -X POST http://localhost:8084/api/v1/auth/token -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}' | jq -r .accessToken)
ADMIN=$(curl -s -X POST http://localhost:8084/api/v1/auth/token -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"Admin@123!"}' | jq -r .accessToken)
```

Then send it with every call: `-H "Authorization: Bearer $TOKEN"`.

| Login problem | Response |
|---|---|
| Wrong username or password | `401` `authentication-failed` |
| Missing username or password | `400` `validation-error` |
| More than 5 attempts in a minute | `429` |

The token is valid for **15 minutes**. When it expires you get `401` — just log in again.

**Who can do what** — every user has one or more **roles**. In the reference sections below, "Who" says which role an
endpoint needs:

| User | Password | Roles |
|---|---|---|
| `admin` | `Admin@123!` | ADMIN, USER |
| `alice` | `Alice@123!` | USER |
| `bob` | `Bob@123!` | USER |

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


## Part 2 — How gRPC calls look

- gRPC is binary, so you use a gRPC client (here `grpcurl`) instead of plain curl. It converts your JSON to protobuf.
- The service is `reference.product.v1.ProductService`. The server supports **reflection**, so `grpcurl` discovers
  methods and message shapes by itself — no `.proto` file needed.
- The token goes in a metadata header named `authorization` (lower case): `-H "authorization: Bearer $TOKEN"`.
- JSON field names can be written in `snake_case` (`price_cents`) or `lowerCamelCase` (`priceCents`).
- **Money is in cents** (`price_cents: 4999` = 49.99) to avoid rounding errors.
- Errors are a **status code** (e.g. `NotFound`) plus a message, not an HTTP status.

```bash
grpcurl -plaintext localhost:9095 list
# grpc.health.v1.Health
# grpc.reflection.v1alpha.ServerReflection
# reference.product.v1.ProductService

grpcurl -plaintext localhost:9095 describe reference.product.v1.ProductService
grpcurl -plaintext localhost:9095 describe reference.product.v1.CreateProductRequest
```

Short-hand used below: `S=reference.product.v1.ProductService`.

---

## Part 3 — Scenarios

### Scenario A — Create, read, update, delete one product (unary calls)

```bash
S=reference.product.v1.ProductService
grpcurl -plaintext -H "authorization: Bearer $ADMIN" \
  -d '{"sku":"LAMP-001","name":"Desk Lamp","description":"LED","price_cents":4990,"stock":25,"category":"home"}' \
  localhost:9095 $S/CreateProduct
# {"id":"8f0c…","sku":"LAMP-001","name":"Desk Lamp","price_cents":"4990","stock":25,"category":"home",…}

grpcurl -plaintext -H "authorization: Bearer $TOKEN" -d '{"id":"8f0c…"}' localhost:9095 $S/GetProduct

# Update: send only what changes (wrapper fields — omitted means "leave as is")
grpcurl -plaintext -H "authorization: Bearer $ADMIN" -d '{"id":"8f0c…","price_cents":4490,"stock":30}' localhost:9095 $S/UpdateProduct

grpcurl -plaintext -H "authorization: Bearer $ADMIN" -d '{"id":"8f0c…"}' localhost:9095 $S/DeleteProduct   # → {}
```

(`int64` values such as `price_cents` are printed as strings in JSON — that is normal protobuf JSON. Fields with an empty, zero or
`false` value are left out; add `-emit-defaults` to see them.)

### Scenario B — Stream the catalogue (server streaming)

```bash
grpcurl -plaintext -H "authorization: Bearer $TOKEN" -d '{"category":"home","in_stock_only":true,"limit":50}' localhost:9095 $S/ListProducts
```

Products arrive one message at a time; the stream ends after `limit` items or the last product. Press `Ctrl+C` to
stop early — the server notices the cancellation and stops reading the database.

### Scenario C — Import many products in one call (client streaming)

```bash
grpcurl -plaintext -H "authorization: Bearer $ADMIN" -d @ localhost:9095 $S/BulkCreateProducts <<'EOF'
{"sku":"PEN-001","name":"Pen","price_cents":150,"stock":500}
{"sku":"PEN-001","name":"Pen again","price_cents":150,"stock":1}
{"sku":"bad sku","name":"Broken","price_cents":100,"stock":1}
{"sku":"PAD-001","name":"Notepad","price_cents":390,"stock":200}
EOF
```

```json
{ "received": 4, "created": 2, "products": [ {"sku":"PEN-001",…}, {"sku":"PAD-001",…} ],
  "errors": [ {"index":1,"code":"ALREADY_EXISTS","message":"SKU already exists: PEN-001"},
              {"index":2,"code":"INVALID_ARGUMENT","message":"sku must be 3-100 chars of A-Z, 0-9 or '-'"} ] }
```

One bad item does not stop the import; each problem is reported with its position (`index`, starting at 0).

### Scenario D — Negotiate prices interactively (bidirectional streaming)

```bash
grpcurl -plaintext -H "authorization: Bearer $ADMIN" -d @ localhost:9095 $S/NegotiatePrice <<'EOF'
{"product_id":"8f0c…","proposed_price_cents":5200,"reason":"supplier increase"}
{"product_id":"8f0c…","proposed_price_cents":9000}
EOF
```

```json
{"product_id":"8f0c…","accepted":true,"current_price_cents":"5200","message":"Price updated"}
{"product_id":"8f0c…","current_price_cents":"5200","message":"Rejected: change exceeds 20% of current price"}
```

(No `accepted` field means `false`.)

Each proposal gets its own answer right away. A change of more than ±20 % of the current price is rejected. An
invalid proposal (unknown product, price ≤ 0) ends the stream with an error; decisions already made stay applied.

### Scenario E — From Java

The project contains `ProductGrpcClient` (`src/main/java/.../client`) which shows the same calls with a deadline on
each one and the token attached as call credentials. Generate clients for other languages from
`src/main/proto/product.proto` with `protoc`.

---

## Part 4 — RPC reference

Messages:

| Message | Fields |
|---|---|
| `Product` | `id`, `sku`, `name`, `description`, `price_cents` (int64), `stock`, `category`, `created_at`, `updated_at` |
| `CreateProductRequest` | `sku`, `name`, `description`, `price_cents`, `stock`, `category` |
| `UpdateProductRequest` | `id` + optional wrappers `name`, `description`, `price_cents`, `stock`, `category` |
| `ListProductsRequest` | `category` (empty = all), `in_stock_only`, `limit` (0 = no limit) |
| `BulkCreateResponse` | `received`, `created`, `products[]`, `errors[] {index, code, message}` |
| `PriceProposal` | `product_id`, `proposed_price_cents`, `reason` |
| `PriceDecision` | `product_id`, `accepted`, `current_price_cents`, `message` |

| RPC | Type | Who | Rules | Errors |
|---|---|---|---|---|
| `GetProduct` | unary | USER | `id` must be a UUID | `INVALID_ARGUMENT` bad id · `NOT_FOUND` |
| `CreateProduct` | unary | ADMIN | `sku` 3–100 chars `A-Z 0-9 -`, unique · `name` required ≤255 · `price_cents` ≥ 0 · `stock` ≥ 0 | `INVALID_ARGUMENT` · `ALREADY_EXISTS` · `PERMISSION_DENIED` |
| `UpdateProduct` | unary | ADMIN | only fields present are changed; same rules; `name` not blank | `INVALID_ARGUMENT` · `NOT_FOUND` · `ABORTED` (changed concurrently, retry) |
| `DeleteProduct` | unary | ADMIN | — | `NOT_FOUND` |
| `ListProducts` | server stream | USER | sorted by name; `category` and `in_stock_only` filter; `limit` caps the count | `UNAUTHENTICATED` |
| `BulkCreateProducts` | client stream | ADMIN | up to 1,000 items; per-item errors in the response | per item: `INVALID_ARGUMENT`, `ALREADY_EXISTS`, `RESOURCE_EXHAUSTED` (over 1,000) |
| `NegotiatePrice` | bidi stream | ADMIN | proposal > 0; accepted when within ±20 % | stream ends with `INVALID_ARGUMENT` / `NOT_FOUND` |

Every call also needs a valid token: missing/invalid → `UNAUTHENTICATED`; valid but not ADMIN where required →
`PERMISSION_DENIED`. Health (`grpc.health.v1.Health/Check`) and reflection are open.

---

## Part 5 — Status codes and FAQ

| Code | grpcurl shows | Meaning | What to do |
|---|---|---|---|
| 3 | `InvalidArgument` | Bad input (message says which) | Fix the field |
| 5 | `NotFound` | Unknown id | Check the id |
| 6 | `AlreadyExists` | Duplicate SKU | Use another SKU |
| 7 | `PermissionDenied` | Not ADMIN | Use the admin token |
| 10 | `Aborted` | Concurrent update | Retry |
| 13 | `Internal` | Server error (`errorId=…` in the message) | Report the errorId |
| 14 | `Unavailable` | Server not reachable / TLS mismatch | Is it running? use `-plaintext` locally |
| 16 | `Unauthenticated` | No/invalid/expired token | Get a new token on port 8084 |
| 4 | `DeadlineExceeded` | Took longer than your client's deadline | Raise the deadline or use `limit` |

**Where do I get a token?** From the HTTP port: `POST http://localhost:8084/api/v1/auth/token` (Part 1). It is the
same token for HTTP and gRPC.

**Why `-plaintext`?** Locally the server has no TLS. In production gRPC must run over TLS — then drop `-plaintext`.

**How do I check the server is healthy?** `grpcurl -plaintext localhost:9095 grpc.health.v1.Health/Check` → `{"status":"SERVING"}`.

