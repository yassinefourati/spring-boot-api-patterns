package com.reference.sse;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@AutoConfigureTestRestTemplate
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"app.rate-limit.login-per-minute=1000", "app.rate-limit.api-per-minute=1000",
                  "app.sse.metrics-interval-ms=200"})
@Testcontainers
class SseIntegrationTest {

    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @LocalServerPort int port;
    @Autowired TestRestTemplate rest;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<CompletableFuture<?>> open = new ArrayList<>();

    @AfterEach
    void closeStreams() { open.forEach(f -> f.cancel(true)); }

    // ── helpers ──────────────────────────────────────────────────────────

    private String token(String user, String password) {
        return (String) rest.postForEntity("/api/v1/auth/token", Map.of("username", user, "password", password), Map.class)
            .getBody().get("accessToken");
    }

    private HttpHeaders bearer(String token) {
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(token);
        h.setContentType(MediaType.APPLICATION_JSON);
        return h;
    }

    /** Opens a stream and collects raw SSE lines into a queue. Returns the HTTP status. */
    private int stream(String path, String token, String lastEventId, BlockingQueue<String> lines) throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Accept", "text/event-stream").timeout(Duration.ofSeconds(30));
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (lastEventId != null) req.header("Last-Event-ID", lastEventId);
        CompletableFuture<HttpResponse<Stream<String>>> f = http.sendAsync(req.build(), HttpResponse.BodyHandlers.ofLines());
        open.add(f);
        HttpResponse<Stream<String>> res = f.get(10, TimeUnit.SECONDS);
        if (res.statusCode() == 200) {
            CompletableFuture.runAsync(() -> res.body().forEach(lines::add));
        }
        return res.statusCode();
    }

    /** Waits for a data: line containing the text; returns the id: line that preceded it. */
    private static String awaitData(BlockingQueue<String> lines, String contains) throws InterruptedException {
        String lastId = null;
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            String line = lines.poll(500, TimeUnit.MILLISECONDS);
            if (line == null) continue;
            if (line.startsWith("id:")) lastId = line.substring(3).trim();
            if (line.startsWith("data:") && line.contains(contains)) return lastId == null ? "" : lastId;
        }
        throw new AssertionError("No SSE data containing '" + contains + "' within 5s");
    }

    // ── tests ────────────────────────────────────────────────────────────

    @Test
    void streams_require_authentication_and_audit_requires_admin() throws Exception {
        assertThat(stream("/api/v1/sse/notifications", null, null, new LinkedBlockingQueue<>())).isEqualTo(401);
        assertThat(stream("/api/v1/sse/audit", token("alice", "Alice@123!"), null, new LinkedBlockingQueue<>())).isEqualTo(403);
    }

    @Test
    void notifications_are_broadcast_or_targeted() throws Exception {
        BlockingQueue<String> alice = new LinkedBlockingQueue<>();
        BlockingQueue<String> bob = new LinkedBlockingQueue<>();
        assertThat(stream("/api/v1/sse/notifications", token("alice", "Alice@123!"), null, alice)).isEqualTo(200);
        assertThat(stream("/api/v1/sse/notifications", token("bob", "Bob@123!"), null, bob)).isEqualTo(200);
        awaitData(alice, "subscriberId");
        awaitData(bob, "subscriberId");
        String admin = token("admin", "Admin@123!");

        rest.exchange("/admin/notifications", HttpMethod.POST,
            new HttpEntity<>(Map.of("message", "for-everyone", "level", "INFO"), bearer(admin)), Map.class);
        awaitData(alice, "for-everyone");
        awaitData(bob, "for-everyone");

        rest.exchange("/admin/notifications", HttpMethod.POST,
            new HttpEntity<>(Map.of("message", "only-bob", "level", "WARN", "username", "bob"), bearer(admin)), Map.class);
        awaitData(bob, "only-bob");
        rest.exchange("/admin/notifications", HttpMethod.POST,
            new HttpEntity<>(Map.of("message", "marker", "level", "INFO"), bearer(admin)), Map.class);
        // alice receives the next broadcast but never bob's private one
        List<String> seen = new ArrayList<>();
        awaitData(alice, "marker");
        alice.drainTo(seen);
        assertThat(String.join("\n", seen)).doesNotContain("only-bob");
    }

    @Test
    void missed_events_are_replayed_after_last_event_id() throws Exception {
        String admin = token("admin", "Admin@123!");
        BlockingQueue<String> first = new LinkedBlockingQueue<>();
        stream("/api/v1/sse/notifications", admin, null, first);
        awaitData(first, "subscriberId");
        rest.exchange("/admin/notifications", HttpMethod.POST,
            new HttpEntity<>(Map.of("message", "before-drop"), bearer(admin)), Map.class);
        String id = awaitData(first, "before-drop");

        rest.exchange("/admin/notifications", HttpMethod.POST,
            new HttpEntity<>(Map.of("message", "while-away"), bearer(admin)), Map.class);

        BlockingQueue<String> resumed = new LinkedBlockingQueue<>();
        stream("/api/v1/sse/notifications", admin, id, resumed);
        awaitData(resumed, "while-away");
    }

    @Test
    void metrics_stream_and_audit_persistence() throws Exception {
        String admin = token("admin", "Admin@123!");
        BlockingQueue<String> metrics = new LinkedBlockingQueue<>();
        stream("/api/v1/sse/metrics", admin, null, metrics);
        awaitData(metrics, "heapUsedMb");

        BlockingQueue<String> audit = new LinkedBlockingQueue<>();
        stream("/api/v1/sse/audit", admin, null, audit);
        awaitData(audit, "subscriberId");
        ResponseEntity<Map> created = rest.exchange("/admin/audit", HttpMethod.POST,
            new HttpEntity<>(Map.of("action", "DELETE", "resourceType", "user", "resourceId", "42"), bearer(admin)), Map.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        awaitData(audit, "\"resourceId\":\"42\"");

        ResponseEntity<Map> page = rest.exchange("/api/v1/audit?action=DELETE", HttpMethod.GET, new HttpEntity<>(bearer(admin)), Map.class);
        assertThat((List<?>) page.getBody().get("content")).isNotEmpty();
    }

    @Test
    void admin_input_is_validated() {
        String admin = token("admin", "Admin@123!");
        assertThat(rest.exchange("/admin/notifications", HttpMethod.POST,
            new HttpEntity<>(Map.of("message", "x", "level", "LOUD"), bearer(admin)), Map.class).getStatusCode())
            .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rest.exchange("/admin/audit", HttpMethod.POST,
            new HttpEntity<>(Map.of("action", "lower-case"), bearer(admin)), Map.class).getStatusCode())
            .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rest.exchange("/admin/notifications", HttpMethod.POST,
            new HttpEntity<>(Map.of("message", "x"), bearer(token("alice", "Alice@123!"))), Map.class).getStatusCode())
            .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(rest.exchange("/api/v1/metrics/history?name=nope", HttpMethod.GET,
            new HttpEntity<>(bearer(admin)), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
