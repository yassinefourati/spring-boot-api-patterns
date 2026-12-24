package com.reference.graphql;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.graphql.client.WebSocketGraphQlClientInterceptor;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.springframework.web.reactive.socket.client.ReactorNettyWebSocketClient;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@AutoConfigureTestRestTemplate
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"app.rate-limit.login-per-minute=1000", "app.rate-limit.api-per-minute=1000"})
@Testcontainers
class GraphqlIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @LocalServerPort int port;
    @Autowired TestRestTemplate rest;

    HttpGraphQlTester anonymous;

    @BeforeEach
    void setUp() {
        anonymous = HttpGraphQlTester.create(WebTestClient.bindToServer().baseUrl("http://localhost:" + port + "/graphql").build());
    }

    private HttpGraphQlTester as(String user, String password) {
        Map<?, ?> token = rest.postForObject("/api/v1/auth/token", Map.of("username", user, "password", password), Map.class);
        return anonymous.mutate().header("Authorization", "Bearer " + token.get("accessToken")).build();
    }

    @Test
    void products_are_public_and_paginated() {
        anonymous.document("{ products(page: 0, size: 2) { content { id name price } pageInfo { size totalElements hasNext } } }")
            .execute()
            .path("products.content").entityList(Map.class).hasSize(2)
            .path("products.pageInfo.size").entity(Integer.class).isEqualTo(2);
    }

    @Test
    void orders_require_authentication() {
        anonymous.document("{ orders { content { id } } }")
            .execute()
            .errors().satisfy(errors -> assertThat(errors).anyMatch(e -> e.getErrorType().toString().equals("UNAUTHORIZED")));
    }

    @Test
    void user_cannot_create_products() {
        as("alice", "Alice@123!").document("mutation { createProduct(input: {name: \"X\", price: 1, stock: 1}) { id } }")
            .execute()
            .errors().satisfy(errors -> assertThat(errors).anyMatch(e -> e.getErrorType().toString().equals("FORBIDDEN")));
    }

    @Test
    void invalid_input_is_reported_per_field() {
        as("admin", "Admin@123!").document("mutation { createProduct(input: {name: \"\", price: -1, stock: 1}) { id } }")
            .execute()
            .errors().satisfy(errors -> assertThat(errors).anyMatch(e -> e.getErrorType().toString().equals("BAD_REQUEST")));
    }

    @Test
    void order_lifecycle_reserves_and_releases_stock_and_batches_relations() {
        HttpGraphQlTester alice = as("alice", "Alice@123!");
        String customerId = alice.document("mutation { createCustomer(input: {name: \"Test\", email: \"t-" + UUID.randomUUID() + "@x.com\"}) { id } }")
            .execute().path("createCustomer.id").entity(String.class).get();
        String productId = as("admin", "Admin@123!").document("mutation { createProduct(input: {name: \"Widget\", price: 10, stock: 5}) { id } }")
            .execute().path("createProduct.id").entity(String.class).get();

        String orderId = alice.document("mutation($c: UUID!, $p: UUID!) { createOrder(input: {customerId: $c, items: [{productId: $p, quantity: 3}]}) "
                + "{ id totalAmount status customer { id } items { quantity product { stock } } } }")
            .variable("c", customerId).variable("p", productId)
            .execute()
            .path("createOrder.status").entity(String.class).isEqualTo("PENDING")
            .path("createOrder.items[0].product.stock").entity(Integer.class).isEqualTo(2)
            .path("createOrder.id").entity(String.class).get();

        alice.document("mutation($p: UUID!, $c: UUID!) { createOrder(input: {customerId: $c, items: [{productId: $p, quantity: 3}]}) { id } }")
            .variable("c", customerId).variable("p", productId)
            .execute()
            .errors().satisfy(errors -> assertThat(errors).anyMatch(e -> e.getMessage().contains("in stock")));

        alice.document("mutation($id: UUID!) { cancelOrder(id: $id) { status items { product { stock } } } }")
            .variable("id", orderId)
            .execute()
            .path("cancelOrder.status").entity(String.class).isEqualTo("CANCELLED")
            .path("cancelOrder.items[0].product.stock").entity(Integer.class).isEqualTo(5);
    }

    @Test
    void order_created_subscription_delivers_nested_relations() {
        HttpGraphQlTester alice = as("alice", "Alice@123!");
        String customerId = alice.document("mutation { createCustomer(input: {name: \"Subscriber\", email: \"s-" + UUID.randomUUID() + "@x.com\"}) { id } }")
            .execute().path("createCustomer.id").entity(String.class).get();
        String productId = alice.document("{ products(size: 1, filter: {inStock: true}) { content { id } } }")
            .execute().path("products.content[0].id").entity(String.class).get();
        Map<?, ?> token = rest.postForObject("/api/v1/auth/token", Map.of("username", "alice", "password", "Alice@123!"), Map.class);

        WebSocketGraphQlTester socket = WebSocketGraphQlTester
            .builder("ws://localhost:" + port + "/graphql-ws", new ReactorNettyWebSocketClient())
            .interceptor(new WebSocketGraphQlClientInterceptor() {
                @Override
                public Mono<Object> connectionInitPayload() {
                    return Mono.just(Map.of("Authorization", "Bearer " + token.get("accessToken")));
                }
            }).build();
        try {
            StepVerifier.create(socket.document("subscription { orderCreated { status customer { name } items { quantity } } }")
                    .executeSubscription().toFlux())
                .thenAwait(Duration.ofSeconds(1))   // let the subscription reach the server
                .then(() -> alice.document("mutation($c: UUID!, $p: UUID!) { createOrder(input: {customerId: $c, items: [{productId: $p, quantity: 1}]}) { id } }")
                    .variable("c", customerId).variable("p", productId).executeAndVerify())
                .assertNext(r -> r.path("orderCreated.customer.name").entity(String.class).isEqualTo("Subscriber")
                    .path("orderCreated.items[0].quantity").entity(Integer.class).isEqualTo(1))
                .thenCancel()
                .verify(Duration.ofSeconds(10));
        } finally {
            socket.stop().block();
        }
    }
}
