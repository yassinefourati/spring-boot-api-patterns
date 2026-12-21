package com.reference.graphql.config;

import com.reference.graphql.infrastructure.security.JwtService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.springframework.graphql.server.WebGraphQlRequest;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.graphql.server.WebSocketGraphQlInterceptor;
import org.springframework.graphql.server.WebSocketSessionInfo;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * Authenticates GraphQL-over-WebSocket connections (subscriptions at /graphql-ws).
 *
 * Browsers cannot set headers on a WebSocket upgrade, so the client sends the token in the
 * graphql-transport-ws "connection_init" payload: {"Authorization": "Bearer <jwt>"}.
 * A missing or invalid token closes the socket with code 4401 (Unauthorized) before any subscription starts.
 */
@Component
public class SubscriptionAuthInterceptor implements WebSocketGraphQlInterceptor {

    static final String USER_ATTRIBUTE = "graphql.ws.user";

    private final JwtService jwt;

    public SubscriptionAuthInterceptor(JwtService jwt) { this.jwt = jwt; }

    @Override
    public Mono<Object> handleConnectionInitialization(WebSocketSessionInfo session, Map<String, Object> payload) {
        Object header = payload.getOrDefault("Authorization", payload.get("authorization"));
        if (!(header instanceof String value) || !value.startsWith("Bearer ")) {
            return Mono.error(new IllegalStateException("connection_init payload must contain Authorization: Bearer <token>"));
        }
        try {
            Claims claims = jwt.parse(value.substring(7));
            session.getAttributes().put(USER_ATTRIBUTE, claims.getSubject());
            return Mono.just(Map.of());
        } catch (JwtException | IllegalArgumentException e) {
            return Mono.error(new IllegalStateException("Invalid or expired token"));
        }
    }

    @Override
    public Mono<WebGraphQlResponse> intercept(WebGraphQlRequest request, Chain chain) {
        return chain.next(request);
    }
}
