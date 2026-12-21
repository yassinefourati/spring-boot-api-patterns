package com.reference.websocket.api.ws;

import com.reference.websocket.application.Broadcaster;
import com.reference.websocket.infrastructure.security.JwtService;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Security for STOMP frames (the HTTP handshake itself is anonymous):
 *
 *  CONNECT    must carry "Authorization: Bearer <jwt>"; the token's subject becomes the session user.
 *             An invalid/missing token produces a STOMP ERROR frame and the connection is closed.
 *  SUBSCRIBE  only to known destinations; no subscribing to other users' queues.
 *  SEND       only to /app/** (clients can never publish straight to /topic), rate limited per user.
 *             Over the limit, the frame is dropped and the user gets a 429 on /user/queue/errors.
 */
@Component
public class StompAuthChannelInterceptor implements ChannelInterceptor {

    private static final Pattern ALLOWED_SUBSCRIPTIONS = Pattern.compile(
        "^/topic/(chat/[a-z0-9-]{2,50}|presence(/[a-z0-9-]{2,50})?|announcements|activity)$" +
        "|^/user/queue/(private|notifications|errors|pong)$");

    private final JwtService jwt;
    private final SessionRegistry sessions;
    private final Broadcaster broadcaster;
    private final int messagesPer10Seconds;
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    public StompAuthChannelInterceptor(JwtService jwt, SessionRegistry sessions, @Lazy Broadcaster broadcaster,
                                       @Value("${app.websocket.messages-per-10-seconds:20}") int messagesPer10Seconds) {
        this.jwt = jwt;
        this.sessions = sessions;
        this.broadcaster = broadcaster;
        this.messagesPer10Seconds = messagesPer10Seconds;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) return message;

        StompCommand command = accessor.getCommand();
        if (command == StompCommand.CONNECT) {
            Authentication auth = authenticate(accessor.getFirstNativeHeader("Authorization"));
            accessor.setUser(auth);
            sessions.bind(accessor.getSessionId(), auth.getName());
            return message;
        }

        Principal user = accessor.getUser();
        if (command == StompCommand.SUBSCRIBE) {
            requireUser(user);
            String destination = accessor.getDestination();
            if (destination == null || !ALLOWED_SUBSCRIPTIONS.matcher(destination).matches())
                throw new AccessDeniedException("Subscription not allowed: " + destination);
        } else if (command == StompCommand.SEND) {
            requireUser(user);
            String destination = accessor.getDestination();
            if (destination == null || !destination.startsWith("/app/"))
                throw new AccessDeniedException("Clients may only send to /app/** destinations");
            if (!bucket(user.getName()).tryConsume(1)) {
                broadcaster.error(user.getName(), problem(429, "RATE_LIMITED",
                    "Too many messages: max " + messagesPer10Seconds + " per 10 seconds", destination));
                return null;   // drop the frame, keep the connection
            }
        }
        return message;
    }

    private Authentication authenticate(String header) {
        if (header == null || !header.startsWith("Bearer "))
            throw new BadCredentialsException("CONNECT requires an 'Authorization: Bearer <token>' header");
        try {
            Claims claims = jwt.parse(header.substring(7));
            return new UsernamePasswordAuthenticationToken(claims.getSubject(), null, jwt.authorities(claims));
        } catch (JwtException | IllegalArgumentException e) {
            throw new BadCredentialsException("Invalid or expired token");
        }
    }

    private static void requireUser(Principal user) {
        if (user == null) throw new AccessDeniedException("Not authenticated");
    }

    private Bucket bucket(String username) {
        return buckets.computeIfAbsent(username, u -> Bucket.builder()
            .addLimit(Bandwidth.builder().capacity(messagesPer10Seconds)
                .refillGreedy(messagesPer10Seconds, Duration.ofSeconds(10)).build())
            .build());
    }

    static Map<String, Object> problem(int status, String code, String detail, String destination) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("status", status);
        p.put("code", code);
        p.put("detail", detail);
        p.put("destination", destination);
        p.put("timestamp", Instant.now());
        return p;
    }
}
