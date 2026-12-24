# 02 · GraphQL API

Spring for GraphQL with queries, mutations, subscriptions over WebSocket, DataLoader batching, pagination and role checks.

Part of the [Spring API reference collection](../README.md) — Java 21, Spring Boot 4.2, PostgreSQL + Flyway,
JWT security, Problem Details errors, OpenAPI, Micrometer/Prometheus, Testcontainers, Docker and Kubernetes.

## What it shows

- Schema-first: `src/main/resources/graphql/schema.graphqls` (users, customers, products, orders)
- **Queries** with offset pagination (`page`, `size`, `PageInfo`), filtering and sorting
- **Mutations** with validated input types; ordering reserves stock and cancelling returns it (optimistic locking on products and orders)
- **Subscriptions** over `graphql-transport-ws` at `/graphql-ws`: `orderCreated`, `orderStatusChanged`, `productStockChanged` — published only after the transaction commits
- **N+1 prevention**: `@BatchMapping` loads order customers, items and products in one query per field per request
- Errors mapped to GraphQL error classifications (`NOT_FOUND`, `BAD_REQUEST`, `FORBIDDEN`, …) with the field path
- `@PreAuthorize` on resolvers; GraphiQL at `/graphiql`

## Quick start

```bash
docker compose -f docker/docker-compose.yml up --build      # app + postgres
```

| What | URL |
|---|---|
| GraphQL endpoint | `POST http://localhost:8082/graphql` |
| GraphiQL (browser IDE) | http://localhost:8082/graphiql |
| Subscriptions (WebSocket) | `ws://localhost:8082/graphql-ws` |
| Token endpoint (OpenAPI) | http://localhost:8082/swagger-ui.html |

Get a token with `POST /api/v1/auth/token`, then send `Authorization: Bearer <token>`.

| User | Password | Roles |
|---|---|---|
| `admin` | `Admin@123!` | ADMIN, USER |
| `alice` | `Alice@123!` | USER |
| `bob` | `Bob@123!` | USER |

Passwords come from `ADMIN_PASSWORD`, `ALICE_PASSWORD`, `BOB_PASSWORD` (defaults above). They are for local use only.

## API

### Operations

| Type | Field | Who |
|---|---|---|
| Query | `me`, `customers`, `customer`, `products`, `product`, `orders`, `order` | any user |
| Query | `users`, `user` | ADMIN |
| Mutation | `createCustomer`, `updateCustomer`, `createOrder`, `cancelOrder` | any user |
| Mutation | `createProduct`, `updateProduct`, `deleteProduct`, `updateOrderStatus`, `deleteOrder`, `deleteCustomer`, user management | ADMIN |
| Subscription | `orderCreated`, `orderStatusChanged(orderId)`, `productStockChanged` | any user |

Order status transitions: `PENDING → CONFIRMED → SHIPPED → DELIVERED`, and `PENDING|CONFIRMED → CANCELLED`. Anything else is a `BAD_REQUEST` error.

### Examples

```bash
TOKEN=$(curl -s -X POST http://localhost:8082/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}' | jq -r .accessToken)
ADMIN=$(curl -s -X POST http://localhost:8082/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"Admin@123!"}' | jq -r .accessToken)
```

```bash
# Products, first page, filtered and sorted
curl -s http://localhost:8082/graphql -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -d '{
  "query": "query { products(page: 0, size: 5, filter: {inStock: true}, sort: PRICE_ASC) { content { id name price stock category } pageInfo { totalElements hasNext } } }"
}'

# Place an order (stock is reserved atomically)
curl -s http://localhost:8082/graphql -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -d '{
  "query": "mutation($in: CreateOrderInput!) { createOrder(input: $in) { id status totalAmount items { quantity product { name } } } }",
  "variables": { "in": { "customerId": "<customer-id>", "items": [ { "productId": "<product-id>", "quantity": 2 } ] } }
}'
```

Errors come back in the standard `errors` array, for example:

```json
{ "errors": [ { "message": "Insufficient stock for SKU-1: requested 50, available 3",
                "path": ["createOrder"], "extensions": { "classification": "BAD_REQUEST" } } ],
  "data": null }
```

Subscriptions: the WebSocket client sends the token in the `connection_init` payload as `{"Authorization": "Bearer <token>"}` — for example with the `graphql-ws` JavaScript client: `createClient({ url: 'ws://localhost:8082/graphql-ws', connectionParams: { Authorization: 'Bearer ' + token } })`. Then run
`subscription { orderCreated { id totalAmount } }`, then create an order from another tab.

## Project layout

`src/main/java/com/reference/...`: domain/ (entities, rules) · application/ (services, inputs, DomainEvents) · api/ (GraphQL controllers, batch loaders) · config/ (scalars, error resolver) · infrastructure/security

## Tests

```bash
mvn test      # unit tests
mvn verify    # + integration tests, needs Docker
```

Integration (Testcontainers PostgreSQL): queries, mutations, validation errors, authorization, stock reservation, batch loading.

## More documentation

| Document | Contents |
|---|---|
| [**User guide**](USER_GUIDE.md) | Step-by-step scenarios for beginners and a full reference of every endpoint, input rule, response and error |
| [Architecture](docs/ARCHITECTURE.md) | Components, sequence diagram, design decisions |
| [Security](docs/SECURITY.md) | Authentication, authorization matrix, threats and mitigations, production checklist |
| [Deployment](docs/DEPLOYMENT.md) | Docker, Compose, Kubernetes, configuration reference, health and metrics |
| [Troubleshooting](docs/TROUBLESHOOTING.md) | Symptoms, causes and fixes |
| Swagger UI | http://localhost:8082/swagger-ui.html (when running) |
