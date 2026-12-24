# User guide — 02 · GraphQL API

A shop back end (customers, products, orders, users) exposed through **one** GraphQL endpoint: `POST http://localhost:8082/graphql`. Live updates come over WebSocket at `ws://localhost:8082/graphql-ws`.

**Two ways to read this guide**

- **New to APIs?** Read [Part 1 — Basics](#part-1--basics-read-this-first-if-you-are-new-to-apis), then follow the step-by-step
  scenarios in Part 2. Copy each command into a terminal as you go.
- **Developer?** Jump to Part 3, the reference: every endpoint, every input rule, every response and error, with an
  example for each case.

## Contents

1. [Part 1 — Basics](#part-1--basics-read-this-first-if-you-are-new-to-apis)
2. [Part 2 — How GraphQL differs](#part-2--how-graphql-differs)
3. [Part 3 — Scenarios](#part-3--scenarios)
4. [Part 4 — Operation reference](#part-4--operation-reference)
5. [Part 5 — Errors and FAQ](#part-5--errors-and-faq)

## Part 1 — Basics (read this first if you are new to APIs)

### 1.1 What you need

| Tool | Why | Get it |
|---|---|---|
| Docker Desktop | Starts the service and its database with one command | docker.com |
| A terminal | To run the examples. macOS/Linux: the built-in terminal. Windows: **Git Bash** or **WSL** (the examples use bash syntax; PowerShell's `curl` behaves differently) | built in / git-scm.com |
| `curl` | Sends HTTP requests; every example in this guide uses it | built in on macOS/Linux, included in Git Bash |
| `jq` (optional) | Pretty-prints JSON and extracts values such as the token | jqlang.github.io/jq |


Prefer clicking to typing? Open **Swagger UI** at http://localhost:8082/swagger-ui.html: every endpoint is listed with a
**Try it out** button. Click **Authorize** first and paste your token (see 1.3).
Even easier for GraphQL: **GraphiQL** at http://localhost:8082/graphiql has autocomplete and documentation for every field. Add your token in its *Headers* panel: `{"Authorization": "Bearer <token>"}`.

### 1.2 Start the service

From this project's folder:

```bash
docker compose -f docker/docker-compose.yml up --build
```

Wait until the log shows `Started ...Application`. Check it is alive:

```bash
curl http://localhost:8082/actuator/health
# {"status":"UP"}
```

Stop it with `Ctrl+C` (add `-d` to run it in the background, and `docker compose -f docker/docker-compose.yml down` to stop).

### 1.3 Log in and get a token

Almost every call needs a **token**: a long string that proves who you are. You get it by sending a username and
password once, then you attach it to every request in the `Authorization` header.

```bash
curl -s -X POST http://localhost:8082/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}'
```

Response `200`:

```json
{ "accessToken": "eyJhbGciOiJIUzI1NiJ9…", "tokenType": "Bearer", "expiresAt": "2026-12-21T18:45:00Z" }
```

Save it in a variable so the other examples can use it (one for a normal user, one for an admin):

```bash
TOKEN=$(curl -s -X POST http://localhost:8082/api/v1/auth/token -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}' | jq -r .accessToken)
ADMIN=$(curl -s -X POST http://localhost:8082/api/v1/auth/token -H 'Content-Type: application/json' \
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


## Part 2 — How GraphQL differs

- There is **one URL** (`/graphql`) and you always `POST` a JSON body `{"query": "...", "variables": {...}}`.
- You **choose the fields** you want back; nothing more is sent.
- **Queries** read, **mutations** change, **subscriptions** push live events.
- The HTTP status is **200 even when something fails**. Errors are in an `errors` array next to `data`:

```json
{ "data": { "product": null },
  "errors": [ { "message": "Product not found: 7c9e…", "path": ["product"],
                "extensions": { "classification": "NOT_FOUND" } } ] }
```

`extensions.classification` is one of `BAD_REQUEST`, `UNAUTHORIZED`, `FORBIDDEN`, `NOT_FOUND`, `INTERNAL_ERROR`.
Business errors also carry `extensions.code` (e.g. `INSUFFICIENT_STOCK`).

**Helper used in all examples** (paste it once into your terminal; needs `jq`):

```bash
gql() {   # gql '<query>' ['<variables as JSON>'] [token | none]   (default token: $TOKEN)
  local vars="${2:-}"; [ -z "$vars" ] && vars='{}'
  local tok="${3:-$TOKEN}"; local auth=()
  [ "$tok" != none ] && auth=(-H "Authorization: Bearer $tok")
  jq -n --arg q "$1" --argjson v "$vars" '{query: $q, variables: $v}' |
  curl -s http://localhost:8082/graphql -H 'Content-Type: application/json' "${auth[@]}" -d @- | jq .
}
```

---

## Part 3 — Scenarios

### Scenario A — Browse the catalogue (no login needed)

```bash
gql '{ products(page: 0, size: 5) { content { id name price stock category } pageInfo { totalElements totalPages hasNext } } }' '' none

gql 'query($f: ProductFilter) { products(filter: $f, sort: PRICE_ASC) { content { name price stock } } }' \
    '{"f": {"category": "Electronics", "minPrice": 10, "maxPrice": 500, "inStock": true, "search": "mouse"}}' none
```

### Scenario B — Register a customer and place an order

```bash
CUST=$(gql 'mutation($in: CreateCustomerInput!) { createCustomer(input: $in) { id name email } }' \
  '{"in": {"name": "Ada Lovelace", "email": "ada@example.com", "phone": "+44 20 7946 0000"}}' | jq -r .data.createCustomer.id)

PROD=$(gql '{ products(size: 1, filter: {inStock: true}) { content { id } } }' | jq -r '.data.products.content[0].id')

gql 'mutation($in: CreateOrderInput!) { createOrder(input: $in) { id status totalAmount items { quantity unitPrice subtotal product { name stock } } customer { name } } }' \
  "{\"in\": {\"customerId\": \"$CUST\", \"items\": [{\"productId\": \"$PROD\", \"quantity\": 2}]}}"
```

The order starts as `PENDING` and the product's stock drops by 2 immediately (reserved).

### Scenario C — Follow an order through its life

```bash
ORDER=<id from scenario B>
gql 'mutation($id: UUID!) { updateOrderStatus(id: $id, status: CONFIRMED) { id status } }' "{\"id\": \"$ORDER\"}" "$ADMIN"
gql 'mutation($id: UUID!) { updateOrderStatus(id: $id, status: SHIPPED)   { id status } }' "{\"id\": \"$ORDER\"}" "$ADMIN"
gql 'mutation($id: UUID!) { updateOrderStatus(id: $id, status: DELIVERED) { id status } }' "{\"id\": \"$ORDER\"}" "$ADMIN"
```

Allowed moves: `PENDING → CONFIRMED → SHIPPED → DELIVERED`, and `PENDING` or `CONFIRMED → CANCELLED`.
Anything else (e.g. `DELIVERED → PENDING`) returns `BAD_REQUEST` with code `INVALID_TRANSITION`.

### Scenario D — Customer changes their mind

```bash
gql 'mutation($id: UUID!) { cancelOrder(id: $id) { id status } }' "{\"id\": \"$ORDER\"}"
```

Cancelling puts the reserved stock back. Only `PENDING` or `CONFIRMED` orders can be cancelled.

### Scenario E — Watch new orders live

Subscriptions use the `graphql-transport-ws` protocol. With Node.js and the `graphql-ws` package:

```js
import { createClient } from 'graphql-ws';
const client = createClient({ url: 'ws://localhost:8082/graphql-ws',
                              connectionParams: { Authorization: 'Bearer ' + process.env.TOKEN } });
client.subscribe({ query: 'subscription { orderCreated { id totalAmount customer { name } } }' },
                 { next: e => console.log(e.data), error: console.error, complete: () => {} });
```

Then place an order (scenario B) in another terminal. Without a valid token the socket closes with code **4401**.

### Scenario F — Admin manages the catalogue

```bash
gql 'mutation($in: CreateProductInput!) { createProduct(input: $in) { id name price stock } }' \
  '{"in": {"name": "USB-C Hub", "description": "7 ports", "price": 39.90, "stock": 100, "category": "Electronics"}}' "$ADMIN"
gql 'mutation($id: UUID!, $in: UpdateProductInput!) { updateProduct(id: $id, input: $in) { id price stock } }' \
  '{"id": "<product-id>", "in": {"price": 34.90}}' "$ADMIN"
gql 'mutation($id: UUID!) { deleteProduct(id: $id) }' '{"id": "<product-id>"}' "$ADMIN"
```

---

## Part 4 — Operation reference

**Who**: `public` = no token, `USER` = any logged-in user, `ADMIN` = admin only.
Paging arguments everywhere: `page` (default 0), `size` (default 20, must be 1–100, else `BAD_REQUEST` code `INVALID_PAGE`).
Every list returns `{ content: [...], pageInfo: { page size totalElements totalPages hasNext } }`.

### Queries

| Query | Who | Arguments | Returns / notes |
|---|---|---|---|
| `me` | USER | — | My account (`id username email role createdAt`), or `null` if my username is not in the users table |
| `users` | ADMIN | `page`, `size` | Page of users, by username |
| `user(id)` | ADMIN | `id: UUID!` | User or `NOT_FOUND` |
| `products` | public | `page`, `size`, `filter: {category, minPrice ≥ 0, maxPrice ≥ 0, inStock, search (≤100)}`, `sort: CREATED_DESC \| NAME_ASC \| PRICE_ASC \| PRICE_DESC` | Page of products |
| `product(id)` | public | `id` | Product or `NOT_FOUND` |
| `customers` | USER | `page`, `size`, `search` | Page of customers (search in name/e-mail) |
| `customer(id)` | USER | `id` | Customer (with `orders`) or `NOT_FOUND` |
| `orders` | USER | `page`, `size`, `status`, `customerId` | Page of orders, filterable |
| `order(id)` | USER | `id` | Order or `NOT_FOUND` |

Fields you can ask for:

| Type | Fields |
|---|---|
| `Product` | `id name description price stock category createdAt` |
| `Customer` | `id name email phone createdAt orders` |
| `Order` | `id status totalAmount createdAt updatedAt customer items` |
| `OrderItem` | `id quantity unitPrice subtotal product` |
| `User` | `id username email role createdAt` |

Nested fields (`order.customer`, `order.items`, `item.product`, `customer.orders`) are loaded in batches, so asking
for them on a whole page costs one database query per field, not one per row.

### Mutations

| Mutation | Who | Input rules | Possible errors |
|---|---|---|---|
| `createCustomer(input)` | USER | `name` required ≤255 · `email` required, valid · `phone` optional, 7–20 of digits, spaces, `()-`, optional leading `+` | `BAD_REQUEST VALIDATION` (fields listed in `extensions.fields`) · `BAD_REQUEST DUPLICATE` e-mail taken |
| `updateCustomer(id, input)` | USER | same fields, all optional | `NOT_FOUND` · `VALIDATION` · `DUPLICATE` |
| `deleteCustomer(id)` | ADMIN | — | `NOT_FOUND` · `HAS_ORDERS` (customer has orders) |
| `createProduct(input)` | ADMIN | `name` required ≤255 · `description` ≤5000 · `price` required ≥ 0 (up to 4 decimals) · `stock` required ≥ 0 · `category` ≤100 | `VALIDATION` · `FORBIDDEN` for non-admins |
| `updateProduct(id, input)` | ADMIN | same, all optional | `NOT_FOUND` · `VALIDATION` · `CONFLICT` (changed concurrently — retry) |
| `deleteProduct(id)` | ADMIN | — | `NOT_FOUND` · `IN_USE` (appears on orders) |
| `createOrder(input)` | USER | `customerId` required · `items`: 1–50 lines, each `productId` + `quantity` 1–1000 (same product twice is merged) | `NOT_FOUND` customer/product · `INSUFFICIENT_STOCK` (nothing is reserved) · `VALIDATION` · `CONFLICT` |
| `updateOrderStatus(id, status)` | ADMIN | target status | `NOT_FOUND` · `INVALID_TRANSITION` |
| `cancelOrder(id)` | USER | — | `NOT_FOUND` · `INVALID_TRANSITION` (already shipped/delivered/cancelled) |
| `deleteOrder(id)` | ADMIN | — | `ORDER_ACTIVE` (only CANCELLED or DELIVERED orders can be deleted) |
| `createUser(input)` | ADMIN | `username` 3–50 letters/digits/`_`/`-` · `email` valid · `role` `USER` (default) or `ADMIN` | `VALIDATION` · `DUPLICATE` |
| `updateUser(id, input)` | ADMIN | `email`, `role` | `NOT_FOUND` · `VALIDATION` · `DUPLICATE` |
| `deleteUser(id)` | ADMIN | — | `NOT_FOUND` |

`createUser` records a user profile; logging in still uses the accounts described in Part 1.

### Subscriptions (WebSocket `ws://localhost:8082/graphql-ws`)

| Subscription | Who | Arguments | Fires when |
|---|---|---|---|
| `orderCreated` | USER | — | An order is placed (after it is saved) |
| `orderStatusChanged(orderId)` | USER | optional `orderId` to follow one order | Any status change, incl. cancel |
| `productStockChanged` | USER | — | Stock changes because of an order, a cancellation or a product update |

Send the token in `connection_init`: `{"Authorization": "Bearer <token>"}`. No/invalid token → socket closed with 4401.

---

## Part 5 — Errors and FAQ

| Situation | What you get |
|---|---|
| Field/argument typo | `errors[0].extensions.classification = "ValidationError"` (schema check, before any code runs) |
| Missing token on a USER/ADMIN operation | `UNAUTHORIZED` |
| Wrong role | `FORBIDDEN` |
| Unknown id | `NOT_FOUND` |
| Input rule broken | `BAD_REQUEST`, `extensions.code = "VALIDATION"`, `extensions.fields` lists each field |
| Business rule | `BAD_REQUEST` with `extensions.code` (`INSUFFICIENT_STOCK`, `INVALID_TRANSITION`, `DUPLICATE`, `IN_USE`, `HAS_ORDERS`, `ORDER_ACTIVE`, `INVALID_PAGE`) |
| Two people changed the same thing at once | `BAD_REQUEST`, code `CONFLICT` — reload and retry |
| Server problem | `INTERNAL_ERROR` with `extensions.errorId` |
| Login problems, rate limit | Normal HTTP `401`/`429` on `/api/v1/auth/token` (see Part 1) |

**Why is the HTTP status 200 when there is an error?** That is how GraphQL works: one request can contain several
fields and some may succeed while others fail. Always check `errors`.

**Can I send several operations at once?** Yes: one query can ask for `products` and `orders` together.

**How do I discover all fields?** GraphiQL's *Docs* panel, or the schema file `src/main/resources/graphql/schema.graphqls`.

