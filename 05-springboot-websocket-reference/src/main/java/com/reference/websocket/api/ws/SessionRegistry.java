package com.reference.websocket.api.ws;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import org.springframework.web.socket.handler.WebSocketHandlerDecoratorFactory;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps a handle on every open WebSocket session so an admin can force-disconnect a user
 * (e.g. after revoking their access). The STOMP user is attached after CONNECT, so sessions
 * are looked up by the principal on the WebSocketSession at close time.
 */
@Component
public class SessionRegistry implements WebSocketHandlerDecoratorFactory {

    private static final Logger log = LoggerFactory.getLogger(SessionRegistry.class);
    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();
    private final Map<String, String> userBySession = new ConcurrentHashMap<>();

    @Override
    public WebSocketHandler decorate(WebSocketHandler handler) {
        return new WebSocketHandlerDecorator(handler) {
            @Override
            public void afterConnectionEstablished(WebSocketSession session) throws Exception {
                sessions.put(session.getId(), session);
                super.afterConnectionEstablished(session);
            }

            @Override
            public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
                sessions.remove(session.getId());
                userBySession.remove(session.getId());
                super.afterConnectionClosed(session, status);
            }
        };
    }

    /** Called by the auth interceptor once CONNECT is authenticated. */
    void bind(String webSocketSessionId, String username) {
        if (webSocketSessionId != null) userBySession.put(webSocketSessionId, username);
    }

    /** Closes every session of the user; returns how many were closed. */
    public int disconnect(String username) {
        int closed = 0;
        for (Map.Entry<String, String> e : userBySession.entrySet()) {
            if (!e.getValue().equals(username)) continue;
            WebSocketSession s = sessions.get(e.getKey());
            if (s == null || !s.isOpen()) continue;
            try {
                s.close(CloseStatus.POLICY_VIOLATION.withReason("Disconnected by administrator"));
                closed++;
            } catch (IOException ex) {
                log.warn("Could not close session {} of {}: {}", s.getId(), username, ex.getMessage());
            }
        }
        return closed;
    }
}
