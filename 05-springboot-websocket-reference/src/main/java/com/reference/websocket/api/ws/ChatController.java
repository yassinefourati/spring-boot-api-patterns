package com.reference.websocket.api.ws;

import com.reference.websocket.application.ChatService;
import com.reference.websocket.application.PresenceTracker;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.time.Instant;
import java.util.Map;

/**
 * STOMP endpoints (clients send to /app/...):
 *   /app/chat/{room}            post to a room           → /topic/chat/{room}
 *   /app/private/{username}     DM                       → /user/{username}/queue/private (+ echo to sender)
 *   /app/rooms/{room}/join      enter a room             → /topic/presence/{room}
 *   /app/rooms/{room}/leave     leave a room             → /topic/presence/{room}
 *   /app/ping                   latency probe            → /user/queue/pong
 * The sender is always taken from the authenticated session, never from the payload.
 */
@Controller
public class ChatController {

    public record SendMessage(@NotBlank @Size(max = 2000) String content) {}

    private final ChatService chat;
    private final PresenceTracker presence;

    public ChatController(ChatService chat, PresenceTracker presence) {
        this.chat = chat;
        this.presence = presence;
    }

    @MessageMapping("/chat/{room}")
    public void roomMessage(@DestinationVariable String room, @Valid @Payload SendMessage body, Principal user) {
        chat.postToRoom(room, user.getName(), body.content());
    }

    @MessageMapping("/private/{username}")
    public void privateMessage(@DestinationVariable String username, @Valid @Payload SendMessage body, Principal user) {
        chat.sendPrivate(user.getName(), username, body.content());
    }

    @MessageMapping("/rooms/{room}/join")
    public void join(@DestinationVariable String room, @Header("simpSessionId") String sessionId, Principal user) {
        chat.getRoom(room);   // 404 if the room does not exist
        presence.join(sessionId, user.getName(), room);
    }

    @MessageMapping("/rooms/{room}/leave")
    public void leave(@DestinationVariable String room, @Header("simpSessionId") String sessionId, Principal user) {
        presence.leave(sessionId, user.getName(), room);
    }

    @MessageMapping("/ping")
    @SendToUser(destinations = "/queue/pong", broadcast = false)
    public Map<String, Object> ping(@Payload(required = false) Map<String, Object> body) {
        Object clientTs = body == null ? null : body.get("clientTs");
        return Map.of("pong", true, "clientTs", clientTs == null ? 0 : clientTs, "serverTs", Instant.now());
    }
}
