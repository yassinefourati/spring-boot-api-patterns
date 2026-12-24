# 04 · gRPC Service

All four gRPC call types — unary, server streaming, client streaming and bidirectional — with JWT auth, status mapping, deadlines and a Java client.

Part of the [Spring API reference collection](../README.md) — Java 21, Spring Boot 3.5, PostgreSQL + Flyway,
JWT security, Problem Details errors, OpenAPI, Micrometer/Prometheus, Testcontainers, Docker and Kubernetes.

## What it shows

- Proto: `src/main/proto/product.proto` (`reference.product.v1.ProductService`), compiled at build time (protobuf-maven-plugin)
- **Unary**: GetProduct, CreateProduct, UpdateProduct, DeleteProduct
- **Server streaming**: ListProducts (filter by category / in-stock, limit), read page by page and stopped as soon as the client cancels
- **Client streaming**: BulkCreateProducts — per-item errors in the summary, the stream is not aborted by one bad item
- **Bidirectional streaming**: NegotiatePrice — each proposal gets an accept/reject decision (±20 % rule)
- JWT in the `authorization` metadata header, checked by a global server interceptor; roles checked per call
- Domain exceptions → gRPC status codes (`NOT_FOUND`, `INVALID_ARGUMENT`, `ALREADY_EXISTS`, `FAILED_PRECONDITION`, `PERMISSION_DENIED`, `UNAUTHENTICATED`) via `@GrpcAdvice`
- Health service and server reflection enabled (grpcurl works without the proto file)
- `ProductGrpcClient` shows client-side deadlines and per-call credentials

## Quick start

```bash
docker compose -f docker/docker-compose.yml up --build      # app + postgres
```

| What | Address |
|---|---|
| gRPC server | `localhost:9095` (plaintext locally) |
| HTTP (token, health, metrics) | http://localhost:8084 |
| Token endpoint (OpenAPI) | http://localhost:8084/swagger-ui.html |

Get a token with `POST /api/v1/auth/token`, then send `Authorization: Bearer <token>`.

| User | Password | Roles |
|---|---|---|
| `admin` | `Admin@123!` | ADMIN, USER |
| `alice` | `Alice@123!` | USER |
| `bob` | `Bob@123!` | USER |

Passwords come from `ADMIN_PASSWORD`, `ALICE_PASSWORD`, `BOB_PASSWORD` (defaults above). They are for local use only.

## API

### RPCs

| RPC | Type | Role |
|---|---|---|
| `GetProduct` | unary | USER |
| `ListProducts` | server streaming | USER |
| `CreateProduct`, `UpdateProduct`, `DeleteProduct` | unary | ADMIN |
| `BulkCreateProducts` | client streaming | ADMIN |
| `NegotiatePrice` | bidirectional streaming | ADMIN |

Prices are integer cents (`price_cents`) — never floating point for money.

### Examples with grpcurl

```bash
TOKEN=$(curl -s -X POST http://localhost:8084/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}' | jq -r .accessToken)
ADMIN=$(curl -s -X POST http://localhost:8084/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"Admin@123!"}' | jq -r .accessToken)
```

```bash
grpcurl -plaintext localhost:9095 list
grpcurl -plaintext -H "authorization: Bearer $ADMIN" -d '{"sku":"SKU-100","name":"Keyboard","price_cents":4999,"stock":10,"category":"hardware"}' \
  localhost:9095 reference.product.v1.ProductService/CreateProduct
grpcurl -plaintext -H "authorization: Bearer $TOKEN" -d '{"category":"hardware","limit":10}' \
  localhost:9095 reference.product.v1.ProductService/ListProducts
# bidirectional: type one JSON object per line
grpcurl -plaintext -H "authorization: Bearer $ADMIN" -d @ localhost:9095 reference.product.v1.ProductService/NegotiatePrice <<EOF
{"product_id":"<id>","proposed_price_cents":5200}
{"product_id":"<id>","proposed_price_cents":9000}
EOF
```

Errors use standard status codes, e.g. `Code: NotFound, Message: Product not found: …`.

## Project layout

`src/main/java/com/reference/...`: domain/ (entity, repository, exceptions) · application/ (ProductCatalog) · endpoint/ (gRPC service, interceptor, error mapping, proto mapper) · client/ (ProductGrpcClient) · src/main/proto

## Tests

```bash
mvn test      # unit tests
mvn verify    # + integration tests, needs Docker
```

Integration (in-process gRPC + Testcontainers PostgreSQL): all four call types, UNAUTHENTICATED/PERMISSION_DENIED, NOT_FOUND/INVALID_ARGUMENT, per-item bulk errors.

## More documentation

| Document | Contents |
|---|---|
| [**User guide**](USER_GUIDE.md) | Step-by-step scenarios for beginners and a full reference of every endpoint, input rule, response and error |
| [Architecture](docs/ARCHITECTURE.md) | Components, sequence diagram, design decisions |
| [Security](docs/SECURITY.md) | Authentication, authorization matrix, threats and mitigations, production checklist |
| [Deployment](docs/DEPLOYMENT.md) | Docker, Compose, Kubernetes, configuration reference, health and metrics |
| [Troubleshooting](docs/TROUBLESHOOTING.md) | Symptoms, causes and fixes |
| Swagger UI | http://localhost:8084/swagger-ui.html (when running) |
