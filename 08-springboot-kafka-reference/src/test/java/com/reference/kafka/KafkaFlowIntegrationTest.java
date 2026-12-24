package com.reference.kafka;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.*;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.kafka.ConfluentKafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.utility.DockerImageName;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

@AutoConfigureTestRestTemplate
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "app.kafka.retry.attempts=2",
    "app.kafka.retry.initial-interval=PT0.1S",
    "app.kafka.outbox.poll-interval-ms=200",
    "app.rate-limit.login-per-minute=1000",
    "app.rate-limit.api-per-minute=10000"
})
class KafkaFlowIntegrationTest {

    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @ServiceConnection
    static ConfluentKafkaContainer kafka = new ConfluentKafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.6.1"));

    // Started once and left to Testcontainers to remove at JVM exit, so they outlive the Spring context
    static { Startables.deepStart(postgres, kafka).join(); }

    @Autowired TestRestTemplate rest;
    @Autowired KafkaTemplate<String, String> template;
    @Autowired com.reference.kafka.application.IdempotentConsumer idempotentConsumer;

    // ── helpers ──────────────────────────────────────────────────────────

    private HttpHeaders auth(String user, String password) {
        String token = (String) rest.postForEntity("/api/v1/auth/token", Map.of("username", user, "password", password), Map.class)
            .getBody().get("accessToken");
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(token);
        h.setContentType(MediaType.APPLICATION_JSON);
        return h;
    }

    private HttpHeaders admin() { return auth("admin", "Admin@123!"); }

    private Map<String, Object> placeOrder(String customerId, long unitPrice) {
        ResponseEntity<Map> r = rest.exchange("/api/orders", HttpMethod.POST, new HttpEntity<>(Map.of(
            "customerId", customerId, "currency", "EUR",
            "lines", List.of(Map.of("sku", "SKU-1", "quantity", 2, "unitPriceCents", unitPrice))), auth("alice", "Alice@123!")), Map.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return (Map<String, Object>) r.getBody().get("order");
    }

    private String status(Object orderId) {
        return (String) rest.exchange("/api/orders/" + orderId, HttpMethod.GET, new HttpEntity<>(admin()), Map.class).getBody().get("status");
    }

    private List<Map<String, Object>> page(String url) {
        return (List<Map<String, Object>>) rest.exchange(url, HttpMethod.GET, new HttpEntity<>(admin()), Map.class).getBody().get("content");
    }

    private static void await(Supplier<Boolean> condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < deadline) {
            if (Boolean.TRUE.equals(condition.get())) return;
            Thread.sleep(250);
        }
        throw new AssertionError("Condition not met within 30s");
    }

    // ── tests ────────────────────────────────────────────────────────────

    @Test
    void order_flows_through_outbox_consumer_and_payment() throws Exception {
        Map<String, Object> order = placeOrder("cust-1", 1500);
        assertThat(order.get("status")).isEqualTo("CREATED");
        await(() -> "CONFIRMED".equals(status(order.get("id"))));

        ResponseEntity<Map> paid = rest.exchange("/api/orders/" + order.get("id") + "/payments", HttpMethod.POST,
            new HttpEntity<>(Map.of("amountCents", 3000, "method", "CARD"), admin()), Map.class);
        assertThat(paid.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        await(() -> "PAID".equals(status(order.get("id"))));

        assertThat(rest.exchange("/api/orders/" + order.get("id") + "/payments", HttpMethod.POST,
            new HttpEntity<>(Map.of("amountCents", 1, "method", "CARD"), admin()), Map.class).getStatusCode())
            .isIn(HttpStatus.BAD_REQUEST, HttpStatus.CONFLICT);
    }

    @Test
    void duplicate_delivery_is_processed_once() throws Exception {
        Map<String, Object> order = placeOrder("cust-dup", 100);
        await(() -> "CONFIRMED".equals(status(order.get("id"))));
        Map<String, Object> logged = page("/api/kafka/event-log?topic=order.created&size=100").stream()
            .filter(e -> order.get("id").equals(e.get("key"))).findFirst().orElseThrow();

        // re-send an envelope with the same eventId (what a producer retry or a DLT replay would do)
        String eventId = logged.get("eventId").toString();
        String envelope = "{\"eventId\":\"" + eventId + "\",\"eventType\":\"order.created\",\"version\":1,"
            + "\"occurredAt\":\"2024-01-01T00:00:00Z\",\"aggregateType\":\"Order\",\"aggregateId\":\"" + order.get("id") + "\","
            + "\"data\":{\"orderId\":\"" + order.get("id") + "\",\"customerId\":\"cust-dup\",\"totalCents\":200,\"currency\":\"EUR\",\"lines\":[]}}";
        template.send(new ProducerRecord<>("order.created", order.get("id").toString(), envelope)).get();

        await(() -> page("/api/kafka/event-log?topic=order.created&size=100").stream()
            .anyMatch(e -> eventId.equals(String.valueOf(e.get("eventId"))) && "DUPLICATE".equals(e.get("status"))));
    }

    @Test
    void permanent_failure_goes_to_dlt_and_can_be_discarded() throws Exception {
        Map<String, Object> order = placeOrder("invalid-cust", 100);
        await(() -> page("/api/kafka/dlq?status=NEW&size=100").stream().anyMatch(d -> order.get("id").equals(d.get("key"))));
        Map<String, Object> dl = page("/api/kafka/dlq?status=NEW&size=100").stream()
            .filter(d -> order.get("id").equals(d.get("key"))).findFirst().orElseThrow();
        assertThat(dl.get("originalTopic")).isEqualTo("order.created");
        assertThat((String) dl.get("exceptionClass")).contains("InvalidEventException");
        assertThat(status(order.get("id"))).isEqualTo("CREATED");

        ResponseEntity<Map> discarded = rest.exchange("/api/kafka/dlq/" + dl.get("id") + "/discard", HttpMethod.POST,
            new HttpEntity<>(admin()), Map.class);
        assertThat(discarded.getBody()).containsEntry("status", "DISCARDED");
        assertThat(rest.exchange("/api/kafka/dlq/" + dl.get("id") + "/replay", HttpMethod.POST,
            new HttpEntity<>(admin()), Map.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void transient_failure_is_retried_then_dead_lettered() throws Exception {
        Map<String, Object> order = placeOrder("flaky-cust", 100);
        await(() -> page("/api/kafka/dlq?size=100").stream().anyMatch(d -> order.get("id").equals(d.get("key"))
            && String.valueOf(d.get("exceptionClass")).contains("TransientProcessingException")));
    }

    @Test
    void poison_message_does_not_block_the_partition() throws Exception {
        String key = UUID.randomUUID().toString();
        template.send(new ProducerRecord<>("order.created", key, "this is not json")).get();
        await(() -> page("/api/kafka/dlq?size=100").stream().anyMatch(d -> key.equals(d.get("key"))));
        Map<String, Object> order = placeOrder("cust-after-poison", 100);
        await(() -> "CONFIRMED".equals(status(order.get("id"))));
    }

    @Test
    void legacy_v1_user_event_is_upcast_and_consumed() throws Exception {
        ResponseEntity<Map> r = rest.exchange("/api/events/users/legacy", HttpMethod.POST,
            new HttpEntity<>(Map.of("email", "ada@example.com", "name", "Ada Lovelace"), auth("bob", "Bob@123!")), Map.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        String eventId = r.getBody().get("eventId").toString();
        await(() -> page("/api/kafka/event-log?topic=user.created&size=100").stream()
            .anyMatch(e -> eventId.equals(String.valueOf(e.get("eventId"))) && "PROCESSED".equals(e.get("status"))));
    }

    @Test
    void operations_api_requires_admin_and_input_is_validated() {
        assertThat(rest.exchange("/api/kafka/dlq", HttpMethod.GET, new HttpEntity<>(auth("alice", "Alice@123!")), Map.class)
            .getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(rest.exchange("/api/orders", HttpMethod.POST, new HttpEntity<>(Map.of(
            "customerId", "c", "currency", "EURO", "lines", List.of()), auth("alice", "Alice@123!")), Map.class)
            .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rest.getForEntity("/api/orders/" + UUID.randomUUID(), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    /** Can happen around a rebalance: the old and the new owner of a partition handle the same record. */
    @Test
    void two_consumers_handling_the_same_event_apply_it_once() throws Exception {
        String json = "{\"eventId\":\"" + java.util.UUID.randomUUID() + "\",\"eventType\":\"user.created\",\"version\":2,"
            + "\"occurredAt\":\"2024-01-01T00:00:00Z\",\"data\":{\"userId\":\"" + java.util.UUID.randomUUID() + "\",\"email\":\"a@example.com\",\"firstName\":\"Ada\",\"lastName\":\"Lovelace\"}}";
        var record = new org.apache.kafka.clients.consumer.ConsumerRecord<>("user.created", 0, 0L, "k", json);
        var applied = new java.util.concurrent.atomic.AtomicInteger();
        Runnable consume = () -> idempotentConsumer.handle("race-test", record, e -> {
            applied.incrementAndGet();
            try { Thread.sleep(500); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
        });
        var first = java.util.concurrent.CompletableFuture.runAsync(consume);
        var second = java.util.concurrent.CompletableFuture.runAsync(consume);
        java.util.concurrent.CompletableFuture.allOf(first, second).get(20, java.util.concurrent.TimeUnit.SECONDS);
        assertThat(applied).hasValue(1);
    }
}
