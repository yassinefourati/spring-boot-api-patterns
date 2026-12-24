package com.reference.rest.integration;

import com.reference.rest.infrastructure.adapter.in.web.dto.response.ProductResponse;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.http.MediaType;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ProductIntegrationTest extends BaseIntegrationTest {

    @Autowired TestRestTemplate restTemplate;

    static UUID createdProductId;
    static String adminToken;

    @BeforeAll
    static void loginAsAdmin(@Autowired TestRestTemplate tmpl) {
        ResponseEntity<Map> loginResp = tmpl.postForEntity(
            "/api/v1/auth/login",
            Map.of("username", "admin", "password", "Admin@123!"),
            Map.class);
        if (loginResp.getStatusCode().is2xxSuccessful()) {
            adminToken = (String) loginResp.getBody().get("accessToken");
        }
    }

    private HttpEntity<Map<String, Object>> adminRequest(Map<String, Object> body) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        if (adminToken != null) h.setBearerAuth(adminToken);
        return new HttpEntity<>(body, h);
    }

    @Test @Order(1)
    void list_products_is_public_endpoint() {
        ResponseEntity<Map> resp = restTemplate.getForEntity("/api/v1/products", Map.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody()).containsKey("content");
    }

    @Test @Order(1)
    void list_products_applies_filters() {
        ResponseEntity<Map> resp = restTemplate.getForEntity(
            "/api/v1/products?search=laptop&category=electronics&minPrice=1&maxPrice=99999&inStock=true&active=true", Map.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<Map<String, Object>> content = (List<Map<String, Object>>) resp.getBody().get("content");
        assertThat(content).isNotEmpty().allSatisfy(p -> assertThat(p.get("sku").toString()).startsWith("LAPTOP"));
    }

    @Test @Order(2)
    void create_product_requires_auth() {
        Map<String, Object> body = Map.of(
            "sku", "TEST-001", "name", "Test Product",
            "price", 99.99, "stockQuantity", 100);

        ResponseEntity<Map> unauth = restTemplate.postForEntity("/api/v1/products", body, Map.class);
        assertThat(unauth.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test @Order(3)
    void create_product_as_admin_returns_201() {
        Map<String, Object> body = Map.of(
            "sku", "IT-TEST-001",
            "name", "Integration Test Product",
            "description", "Created in integration test",
            "price", 49.99,
            "stockQuantity", 25,
            "category", "Test",
            "tags", List.of("test", "integration"));

        ResponseEntity<ProductResponse> resp = restTemplate.exchange(
            "/api/v1/products", HttpMethod.POST,
            adminRequest(body), ProductResponse.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(resp.getHeaders().getLocation()).isNotNull();
        assertThat(resp.getBody().getSku()).isEqualTo("IT-TEST-001");
        assertThat(resp.getBody().getStockQuantity()).isEqualTo(25);
        assertThat(resp.getBody().getInStock()).isTrue();
        assertThat(resp.getBody().getId()).isNotNull();

        createdProductId = resp.getBody().getId();
    }

    @Test @Order(4)
    void get_product_by_id_returns_200() {
        assertThat(createdProductId).isNotNull();

        ResponseEntity<ProductResponse> resp = restTemplate.getForEntity(
            "/api/v1/products/" + createdProductId, ProductResponse.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody().getSku()).isEqualTo("IT-TEST-001");
    }

    @Test @Order(5)
    void get_nonexistent_product_returns_404_problem_detail() {
        UUID fakeId = UUID.randomUUID();
        ResponseEntity<Map> resp = restTemplate.getForEntity(
            "/api/v1/products/" + fakeId, Map.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(resp.getBody()).containsKey("type");
        assertThat(resp.getBody()).containsKey("title");
        assertThat(resp.getBody()).containsKey("status");
        assertThat(resp.getBody()).containsKey("detail");
        assertThat(resp.getBody().get("status")).isEqualTo(404);
        assertThat(resp.getBody().get("title")).isEqualTo("Resource Not Found");
    }

    @Test @Order(6)
    void create_duplicate_sku_returns_409() {
        Map<String, Object> body = Map.of(
            "sku", "IT-TEST-001", // duplicate
            "name", "Duplicate Product",
            "price", 9.99, "stockQuantity", 1);

        ResponseEntity<Map> resp = restTemplate.exchange(
            "/api/v1/products", HttpMethod.POST,
            adminRequest(body), Map.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(resp.getBody().get("status")).isEqualTo(409);
        assertThat(resp.getBody()).containsKey("field");
    }

    @Test @Order(7)
    void create_product_invalid_data_returns_400_with_field_errors() {
        Map<String, Object> body = Map.of(
            "sku", "invalid sku!!",        // invalid pattern
            "name", "X",                   // too short
            "price", -5,                   // negative
            "stockQuantity", -1);          // negative

        ResponseEntity<Map> resp = restTemplate.exchange(
            "/api/v1/products", HttpMethod.POST,
            adminRequest(body), Map.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(resp.getBody()).containsKey("errors");
        Map<String, Object> errors = (Map<String, Object>) resp.getBody().get("errors");
        assertThat(errors).containsKey("sku");
        assertThat(errors).containsKey("price");
    }

    @Test @Order(7)
    void bulk_create_reports_the_invalid_item() {
        HttpHeaders h = adminRequest(null).getHeaders();
        List<Map<String, Object>> items = List.of(
            Map.of("sku", "BULK-1", "name", "Valid", "price", 1, "stockQuantity", 1),
            Map.of("sku", "not valid", "name", "Invalid", "price", 1, "stockQuantity", 1));

        ResponseEntity<Map> resp = restTemplate.exchange(
            "/api/v1/products/bulk", HttpMethod.POST, new HttpEntity<>(items, h), Map.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat((Map<String, Object>) resp.getBody().get("errors")).containsOnlyKeys("[1].sku");
    }

    @Test @Order(8)
    void patch_product_partial_update() {
        assertThat(createdProductId).isNotNull();

        Map<String, Object> body = Map.of("price", new BigDecimal("59.99"));

        ResponseEntity<ProductResponse> resp = restTemplate.exchange(
            "/api/v1/products/" + createdProductId, HttpMethod.PATCH,
            adminRequest(body), ProductResponse.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody().getPrice()).isEqualByComparingTo("59.99");
        assertThat(resp.getBody().getVersion()).isEqualTo(1L);
        assertThat(resp.getBody().getSku()).isEqualTo("IT-TEST-001"); // unchanged
    }

    @Test @Order(9)
    void stock_adjust_and_query() {
        assertThat(createdProductId).isNotNull();

        Map<String, Object> body = Map.of(
            "quantity", 50, "reason", "Restock from supplier", "type", "RECEIPT");

        ResponseEntity<Map> resp = restTemplate.exchange(
            "/api/v1/products/" + createdProductId + "/stock/adjust",
            HttpMethod.PATCH, adminRequest(body), Map.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody()).containsEntry("adjustment", 50);
        assertThat((int) resp.getBody().get("currentStock")).isGreaterThan(25);
    }

    @Test @Order(10)
    void delete_product_as_admin_returns_204() {
        assertThat(createdProductId).isNotNull();

        ResponseEntity<Void> resp = restTemplate.exchange(
            "/api/v1/products/" + createdProductId, HttpMethod.DELETE,
            adminRequest(null), Void.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        // Confirm deletion
        ResponseEntity<Map> getResp = restTemplate.getForEntity(
            "/api/v1/products/" + createdProductId, Map.class);
        assertThat(getResp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
