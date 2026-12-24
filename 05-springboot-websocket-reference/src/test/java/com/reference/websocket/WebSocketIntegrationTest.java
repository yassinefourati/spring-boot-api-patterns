package com.reference.websocket;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.*;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.*;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import org.springframework.web.socket.sockjs.client.SockJsClient;
import org.springframework.web.socket.sockjs.client.WebSocketTransport;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.lang.reflect.Type;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@AutoConfigureTestRestTemplate
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"app.rate-limit.login-per-minute=1000", "app.rate-limit.api-per-minute=1000"})
@Testcontainers
class WebSocketIntegrationTest {

    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @LocalServerPort int port;
    @Autowired TestRestTemplate rest;

    private final List<StompSession> open = new ArrayList<>();

    @AfterEach
    void close() { open.forEach(s -> { if (s.isConnected()) s.disconnect(); }); }

    // ── helpers ──────────────────────────────────────────────────────────

    private String token(String user, String password) {
        ResponseEntity<Map> r = rest.postForEntity("/api/v1/auth/token", Map.of("username", user, "password", password), Map.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        return (String) r.getBody().get("accessToken");
    }

    private StompSession connect(String token) throws Exception {
        WebSocketStompClient client = new WebSocketStompClient(
            new SockJsClient(List.of(new WebSocketTransport(new StandardWebSocketClient()))));
        client.setMessageConverter(new MappingJackson2MessageConverter());
        StompHeaders connect = new StompHeaders();
        if (token != null) connect.add("Authorization", "Bearer " + token);
        StompSession s = client.connectAsync("http://localhost:" + port + "/ws", new WebSocketHttpHeaders(), connect,
            new StompSessionHandlerAdapter() {}).get(5, TimeUnit.SECONDS);
        open.add(s);
        return s;
    }

    private static BlockingQueue<Map<String, Object>> subscribe(StompSession s, String destination) throws InterruptedException {
        BlockingQueue<Map<String, Object>> q = new LinkedBlockingQueue<>();
        s.subscribe(destination, new StompFrameHandler() {
            @Override public Type getPayloadType(StompHeaders h) { return Map.class; }
            @SuppressWarnings("unchecked")
            @Override public void handleFrame(StompHeaders h, Object payload) { q.add((Map<String, Object>) payload); }
        });
        Thread.sleep(200);   // let the SUBSCRIBE reach the broker before sending
        return q;
    }

    private HttpHeaders bearer(String token) {
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(token);
        h.setContentType(MediaType.APPLICATION_JSON);
        return h;
    }

    // ── tests ────────────────────────────────────────────────────────────

    @Test
    void connect_without_or_with_bad_token_is_rejected() {
        assertThatThrownBy(() -> connect(null)).isInstanceOf(ExecutionException.class);
        assertThatThrownBy(() -> connect("garbage")).isInstanceOf(ExecutionException.class);
    }

    @Test
    void room_message_is_broadcast_persisted_and_sender_comes_from_token() throws Exception {
        StompSession alice = connect(token("alice", "Alice@123!"));
        StompSession bob = connect(token("bob", "Bob@123!"));
        BlockingQueue<Map<String, Object>> bobRoom = subscribe(bob, "/topic/chat/general");

        alice.send("/app/chat/general", Map.of("content", "hello from alice", "sender", "spoofed"));

        Map<String, Object> received = bobRoom.poll(5, TimeUnit.SECONDS);
        assertThat(received).isNotNull();
        assertThat(received.get("sender")).isEqualTo("alice");
        assertThat(received.get("content")).isEqualTo("hello from alice");

        ResponseEntity<List<Map<String, Object>>> history = rest.exchange("/api/v1/rooms/general/messages?limit=10",
            HttpMethod.GET, new HttpEntity<>(bearer(token("bob", "Bob@123!"))), new ParameterizedTypeReference<>() {});
        assertThat(history.getBody()).extracting(m -> m.get("content")).contains("hello from alice");
    }

    @Test
    void private_message_reaches_recipient_and_errors_go_to_sender_only() throws Exception {
        StompSession alice = connect(token("alice", "Alice@123!"));
        StompSession bob = connect(token("bob", "Bob@123!"));
        BlockingQueue<Map<String, Object>> bobDms = subscribe(bob, "/user/queue/private");
        BlockingQueue<Map<String, Object>> aliceErrors = subscribe(alice, "/user/queue/errors");

        alice.send("/app/private/bob", Map.of("content", "psst"));
        Map<String, Object> dm = bobDms.poll(5, TimeUnit.SECONDS);
        assertThat(dm).containsEntry("sender", "alice").containsEntry("recipient", "bob").containsEntry("type", "PRIVATE");

        alice.send("/app/private/nobody", Map.of("content", "hi"));
        assertThat(aliceErrors.poll(5, TimeUnit.SECONDS)).containsEntry("status", 404);

        alice.send("/app/chat/general", Map.of("content", " "));
        assertThat(aliceErrors.poll(5, TimeUnit.SECONDS)).containsEntry("status", 400);

        alice.send("/app/chat/no-such-room", Map.of("content", "x"));
        assertThat(aliceErrors.poll(5, TimeUnit.SECONDS)).containsEntry("status", 404);
    }

    @Test
    void presence_and_announcements() throws Exception {
        StompSession admin = connect(token("admin", "Admin@123!"));
        BlockingQueue<Map<String, Object>> announcements = subscribe(admin, "/topic/announcements");

        StompSession bob = connect(token("bob", "Bob@123!"));
        bob.send("/app/rooms/engineering/join", Map.of());
        Thread.sleep(300);
        ResponseEntity<List<Map<String, Object>>> online = rest.exchange("/api/v1/presence", HttpMethod.GET,
            new HttpEntity<>(bearer(token("admin", "Admin@123!"))), new ParameterizedTypeReference<>() {});
        assertThat(online.getBody()).anySatisfy(u -> {
            assertThat(u.get("username")).isEqualTo("bob");
            assertThat((List<Object>) u.get("rooms")).contains("engineering");
        });

        ResponseEntity<Map> created = rest.exchange("/api/admin/announcements", HttpMethod.POST,
            new HttpEntity<>(Map.of("message", "maintenance at 5pm"), bearer(token("admin", "Admin@123!"))), Map.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(announcements.poll(5, TimeUnit.SECONDS)).containsEntry("content", "maintenance at 5pm");
    }

    @Test
    void admin_endpoints_require_admin_and_validate_input() {
        String alice = token("alice", "Alice@123!");
        String admin = token("admin", "Admin@123!");

        assertThat(rest.exchange("/api/admin/announcements", HttpMethod.POST,
            new HttpEntity<>(Map.of("message", "x"), bearer(alice)), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(rest.exchange("/api/admin/announcements", HttpMethod.POST,
            new HttpEntity<>(Map.of("message", ""), bearer(admin)), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rest.exchange("/api/admin/notifications", HttpMethod.POST,
            new HttpEntity<>(Map.of("username", "ghost", "message", "hi"), bearer(admin)), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(rest.getForEntity("/api/v1/rooms", String.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void rooms_can_be_created_once_and_deleted_by_admin() {
        String admin = token("admin", "Admin@123!");
        Map<String, String> body = Map.of("slug", "it-ops", "name", "IT Ops");
        assertThat(rest.exchange("/api/v1/rooms", HttpMethod.POST, new HttpEntity<>(body, bearer(admin)), Map.class)
            .getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(rest.exchange("/api/v1/rooms", HttpMethod.POST, new HttpEntity<>(body, bearer(admin)), Map.class)
            .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(rest.exchange("/api/v1/rooms", HttpMethod.POST,
            new HttpEntity<>(Map.of("slug", "Bad Slug", "name", "x"), bearer(admin)), Map.class)
            .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rest.exchange("/api/v1/rooms/it-ops", HttpMethod.DELETE, new HttpEntity<>(bearer(admin)), Void.class)
            .getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    }
}
