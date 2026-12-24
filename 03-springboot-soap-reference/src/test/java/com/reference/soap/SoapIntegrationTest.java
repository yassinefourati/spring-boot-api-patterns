package com.reference.soap;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** Sends real SOAP envelopes over HTTP, exercising security, XSD validation and faults. */
@AutoConfigureTestRestTemplate
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"app.rate-limit.login-per-minute=1000", "app.rate-limit.api-per-minute=1000"})
@Testcontainers
class SoapIntegrationTest {

    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired TestRestTemplate rest;

    private String token(String user, String password) {
        Map<?, ?> r = rest.postForObject("/api/v1/auth/token", Map.of("username", user, "password", password), Map.class);
        return (String) r.get("accessToken");
    }

    private ResponseEntity<String> call(String token, String ns, String body) {
        String envelope = """
            <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:t="%s">
              <soapenv:Body>%s</soapenv:Body>
            </soapenv:Envelope>""".formatted(ns, body);
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.TEXT_XML);
        if (token != null) h.setBearerAuth(token);
        return rest.exchange("/ws", HttpMethod.POST, new HttpEntity<>(envelope, h), String.class);
    }

    private static String extract(String xml, String element) {
        Matcher m = Pattern.compile("<(?:\\w+:)?" + element + ">([^<]+)<").matcher(xml);
        assertThat(m.find()).as("element %s in %s", element, xml).isTrue();
        return m.group(1);
    }

    @Test
    void wsdls_are_published_without_authentication() {
        for (String name : new String[]{"customers", "products", "orders"}) {
            ResponseEntity<String> r = rest.getForEntity("/ws/" + name + ".wsdl", String.class);
            assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(r.getBody()).contains("wsdl:definitions");
        }
    }

    @Test
    void calls_without_token_are_rejected() {
        ResponseEntity<String> r = call(null, "http://reference.com/soap/products",
            "<t:ListProductsRequest/>");
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void invalid_xml_returns_client_fault() {
        ResponseEntity<String> r = call(token("alice", "Alice@123!"), "http://reference.com/soap/customers",
            "<t:GetCustomerRequest><t:id>not-a-uuid</t:id></t:GetCustomerRequest>");
        assertThat(r.getBody()).contains("Fault").contains("Client");
    }

    @Test
    void unknown_customer_returns_not_found_fault_detail() {
        ResponseEntity<String> r = call(token("alice", "Alice@123!"), "http://reference.com/soap/customers",
            "<t:GetCustomerRequest><t:id>00000000-0000-0000-0000-000000000000</t:id></t:GetCustomerRequest>");
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);   // SOAP 1.1 faults use HTTP 500
        assertThat(r.getBody()).contains("NOT_FOUND");
    }

    @Test
    void user_cannot_create_products() {
        ResponseEntity<String> r = call(token("alice", "Alice@123!"), "http://reference.com/soap/products",
            "<t:CreateProductRequest><t:name>X</t:name><t:price>1.00</t:price><t:stock>1</t:stock></t:CreateProductRequest>");
        assertThat(r.getBody()).contains("FORBIDDEN");
    }

    @Test
    void order_flow_reserves_stock_and_cancel_restores_it() {
        String admin = token("admin", "Admin@123!");
        String productId = extract(call(admin, "http://reference.com/soap/products",
            "<t:CreateProductRequest><t:name>Gizmo</t:name><t:price>12.50</t:price><t:stock>4</t:stock></t:CreateProductRequest>").getBody(), "id");
        String customerId = extract(call(admin, "http://reference.com/soap/customers",
            "<t:CreateCustomerRequest><t:firstName>Ada</t:firstName><t:lastName>L</t:lastName><t:email>ada-" + System.nanoTime()
                + "@x.com</t:email></t:CreateCustomerRequest>").getBody(), "id");

        String order = call(admin, "http://reference.com/soap/orders",
            "<t:CreateOrderRequest><t:customerId>" + customerId + "</t:customerId><t:line><t:productId>" + productId
                + "</t:productId><t:quantity>3</t:quantity></t:line></t:CreateOrderRequest>").getBody();
        assertThat(extract(order, "total")).startsWith("37.5");
        String orderId = extract(order, "id");

        String overbook = call(admin, "http://reference.com/soap/orders",
            "<t:CreateOrderRequest><t:customerId>" + customerId + "</t:customerId><t:line><t:productId>" + productId
                + "</t:productId><t:quantity>3</t:quantity></t:line></t:CreateOrderRequest>").getBody();
        assertThat(overbook).contains("INSUFFICIENT_STOCK");

        assertThat(call(admin, "http://reference.com/soap/orders",
            "<t:CancelOrderRequest><t:id>" + orderId + "</t:id></t:CancelOrderRequest>").getBody()).contains("CANCELLED");
        assertThat(extract(call(admin, "http://reference.com/soap/products",
            "<t:GetProductRequest><t:id>" + productId + "</t:id></t:GetProductRequest>").getBody(), "stock")).isEqualTo("4");
    }
}
