# 03 · SOAP Web Services

Contract-first Spring Web Services: three XSD contracts, generated WSDLs, JAXB classes, schema validation and SOAP faults.

Part of the [Spring API reference collection](../README.md) — Java 21, Spring Boot 4.2, PostgreSQL + Flyway,
JWT security, Problem Details errors, OpenAPI, Micrometer/Prometheus, Testcontainers, Docker and Kubernetes.

## What it shows

- **Contract-first**: `src/main/resources/wsdl/{customers,products,orders}.xsd` → JAXB classes generated at build time (`jaxb-maven-plugin`) → WSDL 1.1 published per contract
- Full CRUD for customers and products, order creation with stock reservation, status changes and cancellation
- **Request and response validation** against the XSD (`PayloadValidatingInterceptor`) — invalid XML never reaches the endpoint
- **SOAP faults** with a machine-readable `<detail>` (`code`, `timestamp`; server faults add an `errorId` to find the log line): `Client` faults for bad input / not found / forbidden, `Server` faults for unexpected errors
- JWT bearer authentication on the HTTP layer; ADMIN checks inside endpoints for write operations on products and order status

## Quick start

```bash
docker compose -f docker/docker-compose.yml up --build      # app + postgres
```

| What | URL |
|---|---|
| SOAP endpoint | `POST http://localhost:8083/ws` |
| WSDLs | http://localhost:8083/ws/customers.wsdl · /ws/products.wsdl · /ws/orders.wsdl |
| Token endpoint (OpenAPI) | http://localhost:8083/swagger-ui.html |

Get a token with `POST /api/v1/auth/token`, then send `Authorization: Bearer <token>`.

| User | Password | Roles |
|---|---|---|
| `admin` | `Admin@123!` | ADMIN, USER |
| `alice` | `Alice@123!` | USER |
| `bob` | `Bob@123!` | USER |

Passwords come from `ADMIN_PASSWORD`, `ALICE_PASSWORD`, `BOB_PASSWORD` (defaults above). They are for local use only.

## API

### Operations

| Service (namespace) | Operations |
|---|---|
| Customers (`http://reference.com/soap/customers`) | GetCustomer, ListCustomers, CreateCustomer, UpdateCustomer, DeleteCustomer |
| Products (`http://reference.com/soap/products`) | GetProduct, ListProducts, CreateProduct*, UpdateProduct*, DeleteProduct*, AdjustStock* |
| Orders (`http://reference.com/soap/orders`) | GetOrder, ListOrders, CreateOrder, CancelOrder, UpdateOrderStatus* |

\* ADMIN only. WSDLs are public; calling operations needs a bearer token.

### Example

```bash
TOKEN=$(curl -s -X POST http://localhost:8083/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}' | jq -r .accessToken)
ADMIN=$(curl -s -X POST http://localhost:8083/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"Admin@123!"}' | jq -r .accessToken)
```

```bash
curl -s http://localhost:8083/ws -H "Authorization: Bearer $TOKEN" -H 'Content-Type: text/xml; charset=utf-8' -d '
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:c="http://reference.com/soap/customers">
  <soapenv:Body>
    <c:CreateCustomerRequest>
      <c:firstName>Ada</c:firstName>
      <c:lastName>Lovelace</c:lastName>
      <c:email>ada@example.com</c:email>
    </c:CreateCustomerRequest>
  </soapenv:Body>
</soapenv:Envelope>'
```

A failing call returns HTTP 500 with a SOAP fault (as the SOAP 1.1 spec requires):

```xml
<SOAP-ENV:Fault>
  <faultcode>SOAP-ENV:Client</faultcode>
  <faultstring>Customer not found: 3f6c…</faultstring>
  <detail><err:error xmlns:err="http://reference.com/soap/errors">
    <err:code>NOT_FOUND</err:code><err:timestamp>…</err:timestamp>
  </err:error></detail>
</SOAP-ENV:Fault>
```

Import any WSDL into SoapUI or generate a client with `wsimport`/CXF `wsdl2java`.

## Project layout

`src/main/java/com/reference/...`: domain/ (entities, exceptions) · application/ (CatalogService) · endpoint/ (@Endpoint classes, XML mapping) · config/ (WS config, fault resolver) · infrastructure/security · resources/wsdl/*.xsd

## Tests

```bash
mvn test      # unit tests
mvn verify    # + integration tests, needs Docker
```

Integration (Testcontainers PostgreSQL): SOAP calls over HTTP, schema validation faults, not-found and forbidden faults.

## More documentation

| Document | Contents |
|---|---|
| [**User guide**](USER_GUIDE.md) | Step-by-step scenarios for beginners and a full reference of every endpoint, input rule, response and error |
| [Architecture](docs/ARCHITECTURE.md) | Components, sequence diagram, design decisions |
| [Security](docs/SECURITY.md) | Authentication, authorization matrix, threats and mitigations, production checklist |
| [Deployment](docs/DEPLOYMENT.md) | Docker, Compose, Kubernetes, configuration reference, health and metrics |
| [Troubleshooting](docs/TROUBLESHOOTING.md) | Symptoms, causes and fixes |
| Swagger UI | http://localhost:8083/swagger-ui.html (when running) |
