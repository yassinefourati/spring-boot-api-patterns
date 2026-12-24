package com.reference.rabbitmq;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.lifecycle.Startables;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

@AutoConfigureTestRestTemplate
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "app.rabbit.retry.max-attempts=3",
    "app.rabbit.retry.delay=PT0.3S",
    "app.rate-limit.login-per-minute=1000",
    "app.rate-limit.api-per-minute=10000"
})
class RabbitFlowIntegrationTest {

    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @ServiceConnection
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3.13-management-alpine");

    // Started once and left to Testcontainers to remove at JVM exit, so they outlive the Spring context
    static { Startables.deepStart(postgres, rabbit).join(); }

    @Autowired TestRestTemplate rest;
    @Autowired RabbitTemplate template;
    @Autowired JdbcTemplate jdbc;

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

    private ResponseEntity<Map> post(String path, Object body) {
        return rest.exchange(path, HttpMethod.POST, new HttpEntity<>(body, auth("alice", "Alice@123!")), Map.class);
    }

    private List<Map<String, Object>> page(String url) {
        return (List<Map<String, Object>>) rest.exchange(url, HttpMethod.GET, new HttpEntity<>(admin()), Map.class).getBody().get("content");
    }

    private List<Map<String, Object>> log(String queue, Object messageId) {
        return page("/api/rabbitmq/log?size=100&queue=" + queue).stream()
            .filter(e -> messageId.equals(e.get("messageId"))).toList();
    }

    private static void await(Supplier<Boolean> condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < deadline) {
            if (Boolean.TRUE.equals(condition.get())) return;
            Thread.sleep(200);
        }
        throw new AssertionError("Condition not met within 20s");
    }

    // ── direct + retries + parking lot ───────────────────────────────────

    @Test
    void order_is_processed() throws Exception {
        ResponseEntity<Map> r = post("/api/messages/orders", Map.of("customerId", "c-1", "amountCents", 500, "currency", "EUR"));
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        Object id = r.getBody().get("messageId");
        await(() -> log("orders.q", id).stream().anyMatch(e -> "PROCESSED".equals(e.get("status"))));
    }

    @Test
    void transient_failure_is_retried_through_the_ttl_queue_then_parked_and_replayable() throws Exception {
        Object id = post("/api/messages/orders", Map.of("customerId", "flaky-1", "amountCents", 500, "currency", "EUR"))
            .getBody().get("messageId");
        await(() -> page("/api/rabbitmq/parking?size=100").stream().anyMatch(p -> id.equals(p.get("messageId"))));

        List<Map<String, Object>> attempts = log("orders.q", id);
        assertThat(attempts).filteredOn(e -> "RETRYING".equals(e.get("status"))).hasSize(2);
        assertThat(attempts).filteredOn(e -> "PARKED".equals(e.get("status"))).hasSize(1);

        Map<String, Object> parked = page("/api/rabbitmq/parking?size=100").stream()
            .filter(p -> id.equals(p.get("messageId"))).findFirst().orElseThrow();
        assertThat(parked.get("attempts")).isEqualTo(3);
        assertThat(parked.get("originalRoutingKey")).isEqualTo("order.created");
        assertThat(rest.exchange("/api/rabbitmq/parking/" + parked.get("id") + "/replay", HttpMethod.POST,
            new HttpEntity<>(admin()), Map.class).getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(rest.exchange("/api/rabbitmq/parking/" + parked.get("id") + "/replay", HttpMethod.POST,
            new HttpEntity<>(admin()), Map.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void permanent_failure_is_parked_without_retries() throws Exception {
        Object id = post("/api/messages/orders", Map.of("customerId", "invalid-1", "amountCents", 500, "currency", "EUR"))
            .getBody().get("messageId");
        await(() -> page("/api/rabbitmq/parking?size=100").stream().anyMatch(p -> id.equals(p.get("messageId"))));
        assertThat(log("orders.q", id)).noneMatch(e -> "RETRYING".equals(e.get("status")));
    }

    @Test
    void malformed_json_is_parked_without_retries() throws Exception {
        String id = UUID.randomUUID().toString();
        template.send("orders.direct", "order.created", org.springframework.amqp.core.MessageBuilder.withBody("{not json".getBytes())
            .setContentType(MessageProperties.CONTENT_TYPE_JSON).setMessageId(id).build());
        await(() -> page("/api/rabbitmq/parking?size=100").stream().anyMatch(p -> id.equals(p.get("messageId"))));
        await(() -> log("orders.q", id).stream().anyMatch(e -> "PARKED".equals(e.get("status"))));
        assertThat(log("orders.q", id)).noneMatch(e -> "RETRYING".equals(e.get("status")));
    }

    /** Several consumers get copies of the same message at the same moment. */
    @Test
    void concurrent_copies_are_processed_once() throws Exception {
        List<String> ids = java.util.stream.Stream.generate(() -> UUID.randomUUID().toString()).limit(25).toList();
        for (String id : ids) {
            for (int copy = 0; copy < 4; copy++) {
                template.send("orders.direct", "order.created", org.springframework.amqp.core.MessageBuilder.withBody(
                    ("{\"orderId\":\"" + id + "\",\"customerId\":\"c-race\",\"amountCents\":10,\"currency\":\"EUR\"}").getBytes())
                    .setContentType(MessageProperties.CONTENT_TYPE_JSON).setMessageId(id).build());
            }
        }
        for (String id : ids) {
            await(() -> count(id, "PROCESSED") + count(id, "DUPLICATE") >= 4);
            assertThat(count(id, "PROCESSED")).as("times %s was processed", id).isEqualTo(1);
        }
    }

    private int count(String messageId, String status) {
        return jdbc.queryForObject("SELECT count(*) FROM message_log WHERE message_id = ? AND status = ?", Integer.class, messageId, status);
    }

    @Test
    void same_message_id_is_processed_once() throws Exception {
        String id = UUID.randomUUID().toString();
        String body = "{\"orderId\":\"" + UUID.randomUUID() + "\",\"customerId\":\"c-dup\",\"amountCents\":10,\"currency\":\"EUR\"}";
        for (int i = 0; i < 2; i++) {
            template.send("orders.direct", "order.created", org.springframework.amqp.core.MessageBuilder.withBody(body.getBytes())
                .setContentType(MessageProperties.CONTENT_TYPE_JSON).setMessageId(id).build());
        }
        await(() -> log("orders.q", id).stream().anyMatch(e -> "DUPLICATE".equals(e.get("status"))));
        assertThat(log("orders.q", id)).filteredOn(e -> "PROCESSED".equals(e.get("status"))).hasSize(1);
    }

    // ── topic / fanout / headers ─────────────────────────────────────────

    @Test
    void topic_routing_by_pattern_and_unroutable_is_reported() throws Exception {
        Object critical = post("/api/messages/notifications", Map.of("channel", "sms", "severity", "critical",
            "recipient", "+3312345", "text", "db down")).getBody().get("messageId");
        await(() -> !log("notifications.sms.q", critical).isEmpty() && !log("notifications.critical.q", critical).isEmpty());
        assertThat(log("notifications.email.q", critical)).isEmpty();

        ResponseEntity<Map> push = post("/api/messages/notifications", Map.of("channel", "push", "severity", "info", "text", "x"));
        assertThat(push.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(push.getBody()).containsEntry("routed", false);
    }

    @Test
    void fanout_copies_to_every_queue_and_headers_route_on_headers() throws Exception {
        Object b = post("/api/messages/broadcast", Map.of("type", "price-list-updated", "text", "v42")).getBody().get("messageId");
        await(() -> !log("broadcast.cache.q", b).isEmpty() && !log("broadcast.search.q", b).isEmpty()
            && !log("broadcast.instance", b).isEmpty());

        Object pdf = post("/api/messages/reports", Map.of("title", "Q3", "format", "pdf", "priority", "high")).getBody().get("messageId");
        Object csv = post("/api/messages/reports", Map.of("title", "Ledger", "format", "csv")).getBody().get("messageId");
        await(() -> !log("reports.urgent-pdf.q", pdf).isEmpty() && !log("reports.finance.q", csv).isEmpty());
        assertThat(log("reports.finance.q", pdf)).isEmpty();
    }

    // ── RPC ──────────────────────────────────────────────────────────────

    @Test
    void rpc_returns_quotes_and_maps_errors() {
        ResponseEntity<Map> ok = post("/api/messages/rpc/price", Map.of("sku", "SKU-1", "quantity", 10));
        assertThat(ok.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ok.getBody()).containsEntry("totalCents", 1999 * 10 * 95 / 100);
        assertThat(post("/api/messages/rpc/price", Map.of("sku", "NOPE", "quantity", 1)).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void security_and_validation() {
        assertThat(rest.exchange("/api/rabbitmq/queues", HttpMethod.GET, new HttpEntity<>(auth("alice", "Alice@123!")), Map.class)
            .getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(post("/api/messages/orders", Map.of("customerId", "", "amountCents", -1, "currency", "eur")).getStatusCode())
            .isEqualTo(HttpStatus.BAD_REQUEST);
        List<Map<String, Object>> queues = rest.exchange("/api/rabbitmq/queues", HttpMethod.GET, new HttpEntity<>(admin()), List.class).getBody();
        assertThat(queues).allMatch(q -> Boolean.TRUE.equals(q.get("exists")));
    }
}
