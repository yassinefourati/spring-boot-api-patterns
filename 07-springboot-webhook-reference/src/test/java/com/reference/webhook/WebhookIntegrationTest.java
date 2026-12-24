package com.reference.webhook;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import com.reference.webhook.infrastructure.security.WebhookSignatureVerifier;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.*;
import org.springframework.http.MediaType;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

@AutoConfigureTestRestTemplate
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "app.webhooks.allow-private-targets=true",          // WireMock listens on localhost
    "app.webhooks.delivery.base-delay=PT0.1S",
    "app.webhooks.delivery.max-delay=PT0.5S",
    "app.webhooks.delivery.max-attempts=3",
    "app.webhooks.delivery.poll-interval-ms=200",
    "app.webhooks.incoming.github-secret=gh-test",
    "app.webhooks.incoming.stripe-secret=st-test",
    "app.rate-limit.login-per-minute=1000",
    "app.rate-limit.api-per-minute=10000"
})
class WebhookIntegrationTest {

    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    static WireMockServer receiver = new WireMockServer(wireMockConfig().dynamicPort());

    @BeforeAll static void start() { receiver.start(); }
    @AfterAll static void stop() { receiver.stop(); }
    @BeforeEach void reset() { receiver.resetAll(); }

    /** Endpoints from one test must not receive another test's events. */
    @AfterEach
    void deleteEndpoints() {
        HttpHeaders h = admin();
        List<Map<String, Object>> all = rest.exchange("/api/webhooks/endpoints", HttpMethod.GET, new HttpEntity<>(h), List.class).getBody();
        all.forEach(e -> rest.exchange("/api/webhooks/endpoints/" + e.get("id"), HttpMethod.DELETE, new HttpEntity<>(h), Void.class));
    }

    // Started once and left to Testcontainers to remove at JVM exit, so they outlive the Spring context
    static { postgres.start(); }

    @Autowired TestRestTemplate rest;
    private final WebhookSignatureVerifier signer = new WebhookSignatureVerifier();

    // ── helpers ──────────────────────────────────────────────────────────

    private HttpHeaders admin() {
        String token = (String) rest.postForEntity("/api/v1/auth/token",
            Map.of("username", "admin", "password", "Admin@123!"), Map.class).getBody().get("accessToken");
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(token);
        h.setContentType(MediaType.APPLICATION_JSON);
        return h;
    }

    private Map<String, Object> createEndpoint(String path, List<String> events) {
        ResponseEntity<Map> r = rest.exchange("/api/webhooks/endpoints", HttpMethod.POST, new HttpEntity<>(Map.of(
            "name", "test " + path, "url", receiver.baseUrl() + path, "events", events), admin()), Map.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return r.getBody();
    }

    private Map<String, Object> publish(String type, Map<String, Object> data) {
        ResponseEntity<Map> r = rest.exchange("/api/webhooks/events", HttpMethod.POST,
            new HttpEntity<>(Map.of("type", type, "data", data), admin()), Map.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        return r.getBody();
    }

    private static void await(Supplier<Boolean> condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            if (condition.get()) return;
            Thread.sleep(100);
        }
        throw new AssertionError("Condition not met within 10s");
    }

    private List<Map<String, Object>> deliveries(Object eventId) {
        return (List<Map<String, Object>>) rest.exchange("/api/webhooks/deliveries?eventId=" + eventId, HttpMethod.GET,
            new HttpEntity<>(admin()), Map.class).getBody().get("content");
    }

    // ── outgoing ─────────────────────────────────────────────────────────

    @Test
    void event_is_delivered_signed_to_subscribed_endpoints_only() throws Exception {
        receiver.stubFor(post(urlPathMatching("/hooks/.*")).willReturn(ok()));
        Map<String, Object> orders = createEndpoint("/hooks/orders", List.of("order.completed"));
        createEndpoint("/hooks/users", List.of("user.created"));

        Map<String, Object> published = publish("order.completed", Map.of("orderId", "o-1", "total", 42));
        assertThat(published.get("deliveries")).isEqualTo(1);

        await(() -> receiver.findAll(postRequestedFor(urlEqualTo("/hooks/orders"))).size() == 1);
        LoggedRequest req = receiver.findAll(postRequestedFor(urlEqualTo("/hooks/orders"))).get(0);
        String ts = req.getHeader("X-Webhook-Timestamp");
        assertThat(req.getHeader("X-Webhook-Signature"))
            .isEqualTo(signer.signOutgoing(Long.parseLong(ts), req.getBodyAsString(), (String) orders.get("secret")));
        assertThat(req.getHeader("X-Webhook-Event")).isEqualTo("order.completed");
        assertThat(req.getBodyAsString()).contains("\"orderId\"").contains("o-1");
        assertThat(receiver.findAll(postRequestedFor(urlEqualTo("/hooks/users")))).isEmpty();

        await(() -> "SUCCEEDED".equals(deliveries(published.get("eventId")).get(0).get("status")));
    }

    @Test
    void failing_endpoint_is_retried_then_dead_lettered_and_can_be_replayed() throws Exception {
        receiver.stubFor(post(urlEqualTo("/hooks/flaky")).willReturn(serverError()));
        createEndpoint("/hooks/flaky", List.of("*"));
        Map<String, Object> published = publish("invoice.paid", Map.of("invoiceId", "i-9"));

        await(() -> "DEAD".equals(deliveries(published.get("eventId")).get(0).get("status")));
        assertThat(receiver.findAll(postRequestedFor(urlEqualTo("/hooks/flaky")))).hasSize(3);   // max-attempts

        List<Map<String, Object>> dlq = (List<Map<String, Object>>) rest.exchange("/api/webhooks/dlq", HttpMethod.GET,
            new HttpEntity<>(admin()), Map.class).getBody().get("content");
        Map<String, Object> letter = dlq.stream().filter(d -> "invoice.paid".equals(d.get("eventType"))).findFirst().orElseThrow();

        receiver.stubFor(post(urlEqualTo("/hooks/flaky")).willReturn(ok()));
        assertThat(rest.exchange("/api/webhooks/dlq/" + letter.get("id") + "/retry", HttpMethod.POST,
            new HttpEntity<>(admin()), Map.class).getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        await(() -> deliveries(published.get("eventId")).stream().anyMatch(d -> "SUCCEEDED".equals(d.get("status"))));
    }

    @Test
    void client_errors_are_not_retried_and_410_deactivates_the_endpoint() throws Exception {
        receiver.stubFor(post(urlEqualTo("/hooks/gone")).willReturn(aResponse().withStatus(410)));
        Map<String, Object> ep = createEndpoint("/hooks/gone", List.of("user.created"));
        Map<String, Object> published = publish("user.created", Map.of("userId", "u-1"));

        await(() -> "DEAD".equals(deliveries(published.get("eventId")).get(0).get("status")));
        assertThat(receiver.findAll(postRequestedFor(urlEqualTo("/hooks/gone")))).hasSize(1);
        Map<String, Object> after = rest.exchange("/api/webhooks/endpoints/" + ep.get("id"), HttpMethod.GET,
            new HttpEntity<>(admin()), Map.class).getBody();
        assertThat(after.get("active")).isEqualTo(false);
        assertThat(after).doesNotContainKey("secret");
    }

    @Test
    void ssrf_and_validation_are_enforced_on_registration() {
        for (String url : List.of("http://169.254.169.254/latest/meta-data", "file:///etc/passwd", "http://user:pw@example.com/x")) {
            assertThat(rest.exchange("/api/webhooks/endpoints", HttpMethod.POST, new HttpEntity<>(Map.of(
                "name", "bad", "url", url, "events", List.of("*")), admin()), Map.class).getStatusCode())
                .as(url).isEqualTo(HttpStatus.BAD_REQUEST);
        }
        assertThat(rest.exchange("/api/webhooks/endpoints", HttpMethod.POST, new HttpEntity<>(Map.of(
            "name", "bad", "url", receiver.baseUrl(), "events", List.of("NotAnEvent")), admin()), Map.class).getStatusCode())
            .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rest.getForEntity("/api/webhooks/endpoints", Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    // ── incoming ─────────────────────────────────────────────────────────

    @Test
    void github_webhook_is_verified_stored_once_and_bridged() {
        String body = "{\"ref\":\"refs/heads/main\",\"repository\":{\"full_name\":\"acme/app\"},\"commits\":[{},{}]}";
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set("X-GitHub-Event", "push");
        h.set("X-GitHub-Delivery", UUID.randomUUID().toString());

        h.set("X-Hub-Signature-256", "sha256=deadbeef");
        assertThat(rest.postForEntity("/webhooks/incoming/github", new HttpEntity<>(body, h), Map.class).getStatusCode())
            .isEqualTo(HttpStatus.UNAUTHORIZED);

        h.set("X-Hub-Signature-256", signer.computeOutgoingSignature(body, "gh-test"));
        ResponseEntity<Map> first = rest.postForEntity("/webhooks/incoming/github", new HttpEntity<>(body, h), Map.class);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(first.getBody()).containsEntry("processed", true);

        ResponseEntity<Map> again = rest.postForEntity("/webhooks/incoming/github", new HttpEntity<>(body, h), Map.class);
        assertThat(again.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(again.getBody()).containsEntry("status", "duplicate").containsEntry("id", first.getBody().get("id"));
    }

    @Test
    void stripe_webhook_checks_timestamp_tolerance() {
        String body = "{\"id\":\"evt_" + UUID.randomUUID() + "\",\"type\":\"payment_intent.succeeded\",\"data\":{\"object\":{\"id\":\"pi_1\",\"amount\":500,\"currency\":\"eur\"}}}";
        long now = Instant.now().getEpochSecond();
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);

        h.set("Stripe-Signature", "t=" + (now - 3600) + ",v1=" + signer.signOutgoing(now - 3600, body, "st-test").substring(7));
        assertThat(rest.postForEntity("/webhooks/incoming/stripe", new HttpEntity<>(body, h), Map.class).getStatusCode())
            .isEqualTo(HttpStatus.UNAUTHORIZED);

        h.set("Stripe-Signature", "t=" + now + ",v1=" + signer.signOutgoing(now, body, "st-test").substring(7));
        assertThat(rest.postForEntity("/webhooks/incoming/stripe", new HttpEntity<>(body, h), Map.class).getStatusCode())
            .isEqualTo(HttpStatus.ACCEPTED);
    }

    @Test
    void unknown_generic_source_is_404() {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        assertThat(rest.postForEntity("/webhooks/incoming/nobody", new HttpEntity<>("{}", h), Map.class).getStatusCode())
            .isEqualTo(HttpStatus.NOT_FOUND);
    }
}
