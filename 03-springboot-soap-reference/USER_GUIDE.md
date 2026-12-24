# User guide — 03 · SOAP Web Services

Customers, products and orders exposed as three SOAP services. Every call is an XML message `POST`ed to `http://localhost:8083/ws`; the operation is chosen by the root element of the message body.

**Two ways to read this guide**

- **New to APIs?** Read [Part 1 — Basics](#part-1--basics-read-this-first-if-you-are-new-to-apis), then follow the step-by-step
  scenarios in Part 2. Copy each command into a terminal as you go.
- **Developer?** Jump to Part 3, the reference: every endpoint, every input rule, every response and error, with an
  example for each case.

## Contents

1. [Part 1 — Basics](#part-1--basics-read-this-first-if-you-are-new-to-apis)
2. [Part 2 — How SOAP calls look](#part-2--how-soap-calls-look)
3. [Part 3 — Scenarios](#part-3--scenarios)
4. [Part 4 — Operation reference](#part-4--operation-reference)
5. [Part 5 — Faults and FAQ](#part-5--faults-and-faq)

## Part 1 — Basics (read this first if you are new to APIs)

### 1.1 What you need

| Tool | Why | Get it |
|---|---|---|
| Docker Desktop | Starts the service and its database with one command | docker.com |
| A terminal | To run the examples. macOS/Linux: the built-in terminal. Windows: **Git Bash** or **WSL** (the examples use bash syntax; PowerShell's `curl` behaves differently) | built in / git-scm.com |
| `curl` | Sends HTTP requests; every example in this guide uses it | built in on macOS/Linux, included in Git Bash |
| `jq` (optional) | Pretty-prints JSON and extracts values such as the token | jqlang.github.io/jq |
| SoapUI (optional) | Point-and-click SOAP client: import a WSDL URL and every operation appears as a ready-made request | soapui.org |

Prefer clicking to typing? Open **Swagger UI** at http://localhost:8083/swagger-ui.html: every endpoint is listed with a
**Try it out** button. Click **Authorize** first and paste your token (see 1.3).
The service contracts (WSDLs) are public: http://localhost:8083/ws/customers.wsdl, /ws/products.wsdl, /ws/orders.wsdl. Swagger UI only lists the token endpoint here.

### 1.2 Start the service

From this project's folder:

```bash
docker compose -f docker/docker-compose.yml up --build
```

Wait until the log shows `Started ...Application`. Check it is alive:

```bash
curl http://localhost:8083/actuator/health
# {"status":"UP"}
```

Stop it with `Ctrl+C` (add `-d` to run it in the background, and `docker compose -f docker/docker-compose.yml down` to stop).

### 1.3 Log in and get a token

Almost every call needs a **token**: a long string that proves who you are. You get it by sending a username and
password once, then you attach it to every request in the `Authorization` header.

```bash
curl -s -X POST http://localhost:8083/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}'
```

Response `200`:

```json
{ "accessToken": "eyJhbGciOiJIUzI1NiJ9…", "tokenType": "Bearer", "expiresAt": "2026-12-21T18:45:00Z" }
```

Save it in a variable so the other examples can use it (one for a normal user, one for an admin):

```bash
TOKEN=$(curl -s -X POST http://localhost:8083/api/v1/auth/token -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}' | jq -r .accessToken)
ADMIN=$(curl -s -X POST http://localhost:8083/api/v1/auth/token -H 'Content-Type: application/json' \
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


## Part 2 — How SOAP calls look

A request is an XML **envelope** whose **body** holds one request element:

```xml
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                  xmlns:c="http://reference.com/soap/customers">
  <soapenv:Body>
    <c:GetCustomerRequest>
      <c:id>3f6c2b1e-…</c:id>
    </c:GetCustomerRequest>
  </soapenv:Body>
</soapenv:Envelope>
```

Rules that trip people up:

- Use the right **namespace** per service: customers `http://reference.com/soap/customers`, products
  `http://reference.com/soap/products`, orders `http://reference.com/soap/orders`. Every element (not just the root) is in it.
- **Element order matters** — send elements in the order shown in this guide/WSDL.
- Send `Content-Type: text/xml; charset=utf-8` and the token in `Authorization: Bearer …`.
- Errors come back as a **SOAP fault** with HTTP status **500** (that is the SOAP 1.1 standard). Read the fault, not the status.

**Helper used in all examples** (paste once):

```bash
C=http://reference.com/soap/customers; P=http://reference.com/soap/products; O=http://reference.com/soap/orders
soap() {   # soap <namespace> '<request xml using prefix x:>' [token]
  curl -s http://localhost:8083/ws -H "Authorization: Bearer ${3:-$TOKEN}" \
    -H 'Content-Type: text/xml; charset=utf-8' --data-binary \
    "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\" xmlns:x=\"$1\"><soapenv:Body>$2</soapenv:Body></soapenv:Envelope>"
  echo
}
```

Tip: pipe the output through `xmllint --format -` to indent it.

---

## Part 3 — Scenarios

### Scenario A — Create and look up a customer

```bash
soap $C '<x:CreateCustomerRequest><x:firstName>Ada</x:firstName><x:lastName>Lovelace</x:lastName><x:email>ada@example.com</x:email><x:phone>+44 20 7946 0000</x:phone></x:CreateCustomerRequest>'
```

```xml
<ns2:CreateCustomerResponse xmlns:ns2="http://reference.com/soap/customers">
  <ns2:customer><ns2:id>3f6c2b1e-…</ns2:id><ns2:firstName>Ada</ns2:firstName><ns2:lastName>Lovelace</ns2:lastName>
    <ns2:email>ada@example.com</ns2:email><ns2:phone>+44 20 7946 0000</ns2:phone><ns2:createdAt>2026-12-21T18:30:00Z</ns2:createdAt>
  </ns2:customer>
</ns2:CreateCustomerResponse>
```

```bash
soap $C '<x:GetCustomerRequest><x:id>3f6c2b1e-…</x:id></x:GetCustomerRequest>'
soap $C '<x:ListCustomersRequest><x:page>0</x:page><x:size>10</x:size></x:ListCustomersRequest>'
```

### Scenario B — Admin stocks the catalogue

```bash
soap $P '<x:CreateProductRequest><x:name>Desk Lamp</x:name><x:description>LED, dimmable</x:description><x:price>49.90</x:price><x:stock>25</x:stock></x:CreateProductRequest>' "$ADMIN"
soap $P '<x:AdjustStockRequest><x:id>PRODUCT-ID</x:id><x:delta>10</x:delta></x:AdjustStockRequest>' "$ADMIN"     # +10
soap $P '<x:AdjustStockRequest><x:id>PRODUCT-ID</x:id><x:delta>-3</x:delta></x:AdjustStockRequest>' "$ADMIN"     # −3
soap $P '<x:UpdateProductRequest><x:id>PRODUCT-ID</x:id><x:price>44.90</x:price></x:UpdateProductRequest>' "$ADMIN"
```

### Scenario C — Place an order and follow it

```bash
soap $O '<x:CreateOrderRequest><x:customerId>CUSTOMER-ID</x:customerId>
  <x:line><x:productId>PRODUCT-ID</x:productId><x:quantity>2</x:quantity></x:line></x:CreateOrderRequest>'
# → status PENDING, total computed from current prices, stock reserved

soap $O '<x:UpdateOrderStatusRequest><x:id>ORDER-ID</x:id><x:status>CONFIRMED</x:status></x:UpdateOrderStatusRequest>' "$ADMIN"
soap $O '<x:UpdateOrderStatusRequest><x:id>ORDER-ID</x:id><x:status>SHIPPED</x:status></x:UpdateOrderStatusRequest>' "$ADMIN"
soap $O '<x:ListOrdersRequest><x:customerId>CUSTOMER-ID</x:customerId></x:ListOrdersRequest>'
```

### Scenario D — Cancel an order

```bash
soap $O '<x:CancelOrderRequest><x:id>ORDER-ID</x:id></x:CancelOrderRequest>'
```

Allowed while the order is `PENDING` or `CONFIRMED`; the reserved stock is returned.

### Scenario E — See what a bad request looks like

```bash
soap $C '<x:CreateCustomerRequest><x:firstName>Ada</x:firstName><x:email>not-an-email</x:email></x:CreateCustomerRequest>'
```

```xml
<SOAP-ENV:Fault>
  <faultcode>SOAP-ENV:Client</faultcode>
  <faultstring xml:lang="en">Validation error</faultstring>
  <detail>
    <spring-ws:ValidationError xmlns:spring-ws="http://springframework.org/spring-ws">cvc-complex-type.2.4.a: Invalid content was found starting with element '{"http://reference.com/soap/customers":email}'. One of '{"http://reference.com/soap/customers":lastName}' is expected.</spring-ws:ValidationError>
  </detail>
</SOAP-ENV:Fault>
```

The message tells you exactly which element is wrong or missing (here: `lastName` must come before `email`).

---

## Part 4 — Operation reference

**Who**: every operation needs a token (`USER` = any logged-in user). The WSDL/XSD files need none.
Common types: `id` values are UUIDs; `page` starts at 0; `size` is 1–100 (default 20).

### Customers — namespace `http://reference.com/soap/customers`

| Operation | Who | Request elements (in order) | Response | Faults |
|---|---|---|---|---|
| `GetCustomer` | USER | `id` | `customer` | `NOT_FOUND` |
| `ListCustomers` | USER | `page`?, `size`? | `customer`* , `totalCount` | validation |
| `CreateCustomer` | USER | `firstName` (1–100), `lastName` (1–100), `email` (valid, ≤255), `phone`? (7–20 digits/spaces/`()-`, optional `+`) | `customer` | validation · `DUPLICATE_EMAIL` |
| `UpdateCustomer` | USER | `id`, then any of `firstName`?, `lastName`?, `email`?, `phone`? | `customer` | `NOT_FOUND` · `DUPLICATE_EMAIL` · validation |
| `DeleteCustomer` | USER | `id` | `deleted` = true | `NOT_FOUND` · `HAS_ORDERS` |

`customer` = `id, firstName, lastName, email, phone?, createdAt`.

### Products — namespace `http://reference.com/soap/products`

| Operation | Who | Request elements (in order) | Response | Faults |
|---|---|---|---|---|
| `GetProduct` | USER | `id` | `product` | `NOT_FOUND` |
| `ListProducts` | USER | `page`?, `size`?, `inStockOnly`? | `product`*, `totalCount` | validation |
| `CreateProduct` | ADMIN | `name` (1–255), `description`?, `price` (≥ 0, 2 decimals max), `stock` (≥ 0) | `product` | validation · `FORBIDDEN` |
| `UpdateProduct` | ADMIN | `id`, `name`?, `description`?, `price`? (stock is changed with AdjustStock) | `product` | `NOT_FOUND` · `FORBIDDEN` · `CONFLICT` |
| `AdjustStock` | ADMIN | `id`, `delta` (positive adds, negative removes, not 0) | `product` | `NOT_FOUND` · `ZERO_DELTA` · `INSUFFICIENT_STOCK` (would go below 0) · `FORBIDDEN` |
| `DeleteProduct` | ADMIN | `id` | `deleted` = true | `NOT_FOUND` · `IN_USE` (on an order) · `FORBIDDEN` |

`product` = `id, name, description?, price, stock, createdAt`.

### Orders — namespace `http://reference.com/soap/orders`

| Operation | Who | Request elements (in order) | Response | Faults |
|---|---|---|---|---|
| `GetOrder` | USER | `id` | `order` | `NOT_FOUND` |
| `ListOrders` | USER | `customerId`?, `status`?, `page`?, `size`? | `order`*, `totalCount` | validation |
| `CreateOrder` | USER | `customerId`, `line` 1–50 times: `productId`, `quantity` (1–1000) | `order` (PENDING) | `NOT_FOUND` customer/product · `INSUFFICIENT_STOCK` (nothing reserved) · validation |
| `UpdateOrderStatus` | ADMIN | `id`, `status` | `order` | `NOT_FOUND` · `INVALID_TRANSITION` · `FORBIDDEN` |
| `CancelOrder` | USER | `id` | `order` (CANCELLED) | `NOT_FOUND` · `INVALID_TRANSITION` |

`order` = `id, customerId, status, total, line+ (productId, quantity, unitPrice), createdAt`.
Statuses: `PENDING → CONFIRMED → SHIPPED → DELIVERED`; `PENDING`/`CONFIRMED → CANCELLED`.

---

## Part 5 — Faults and FAQ

| Fault | `faultcode` | `<detail>` | Meaning |
|---|---|---|---|
| Validation error | `Client` | `spring-ws:ValidationError` per problem | XML does not match the contract (missing/extra/misordered element, bad value) |
| `NOT_FOUND` | `Client` | `err:code`, `err:timestamp` | Unknown id |
| `FORBIDDEN` | `Client` | same | Operation needs ADMIN |
| Business rule (`DUPLICATE_EMAIL`, `INSUFFICIENT_STOCK`, `INVALID_TRANSITION`, `IN_USE`, `HAS_ORDERS`, `ZERO_DELTA`, `INVALID_ID`) | `Client` | same | Request is valid XML but not allowed now |
| `CONFLICT` | `Client` | same | Changed concurrently — retry |
| `INTERNAL_ERROR` | `Server` | `err:errorId` | Server problem; quote the errorId |

`err` = namespace `http://reference.com/soap/errors`.

Non-SOAP answers you may also see: **401/403 JSON** when the token is missing/invalid (checked before the SOAP layer),
**404** when the request element is not an operation (wrong namespace or name), **429** for the rate limit.

**How do I generate a client?** Java: `wsimport -keep http://localhost:8083/ws/orders.wsdl` or CXF `wsdl2java`;
.NET: *Add Service Reference*; Python: `zeep` (`zeep.Client('http://localhost:8083/ws/orders.wsdl')`) — then add the
`Authorization` header through the library's transport/session settings.

**Why is my element ignored / rejected?** Check its namespace prefix and its position in the sequence.

