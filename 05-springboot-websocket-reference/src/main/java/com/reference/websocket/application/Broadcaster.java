package com.reference.websocket.application;

import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Single place that knows the destination names. Clients subscribe to:
 *   /topic/chat/{room}          room messages
 *   /topic/presence/{room}      USER_JOINED / USER_LEFT for a room
 *   /topic/presence             ONLINE / OFFLINE for the whole server
 *   /topic/announcements        server-wide announcements
 *   /topic/activity             activity feed (joins, rooms created/deleted, announcements)
 *   /user/queue/private         DMs to me
 *   /user/queue/notifications   notifications to me
 *   /user/queue/errors          errors caused by my own frames
 *   /user/queue/pong            latency probe replies
 */
@Component
public class Broadcaster {

    private final SimpMessagingTemplate template;

    public Broadcaster(SimpMessagingTemplate template) { this.template = template; }

    public void roomMessage(String room, MessageView message) { afterCommit(() -> template.convertAndSend("/topic/chat/" + room, message)); }

    public void roomPresence(String room, String username, boolean joined) {
        template.convertAndSend("/topic/presence/" + room, (Object) event(joined ? "USER_JOINED" : "USER_LEFT",
            "username", username, "room", room));
        activity(joined ? "USER_JOINED" : "USER_LEFT", username + (joined ? " joined #" : " left #") + room);
    }

    public void globalPresence(String username, boolean online) {
        template.convertAndSend("/topic/presence", (Object) event(online ? "ONLINE" : "OFFLINE", "username", username));
        activity(online ? "USER_ONLINE" : "USER_OFFLINE", username + (online ? " came online" : " went offline"));
    }

    public void privateMessage(MessageView message) {
        afterCommit(() -> {
            template.convertAndSendToUser(message.recipient(), "/queue/private", message);
            // echo to the sender's other tabs/devices so conversations stay in sync
            template.convertAndSendToUser(message.sender(), "/queue/private", message);
        });
    }

    public void announcement(MessageView message) {
        afterCommit(() -> template.convertAndSend("/topic/announcements", message));
        activity("ANNOUNCEMENT", message.sender() + ": " + message.content());
    }

    public void notification(String username, String level, String message, String from) {
        template.convertAndSendToUser(username, "/queue/notifications",
            event("NOTIFICATION", "level", level, "message", message, "from", from));
    }

    public void error(String username, Map<String, Object> problem) {
        template.convertAndSendToUser(username, "/queue/errors", problem);
    }

    public void activity(String type, String text) {
        Map<String, Object> payload = event(type, "text", text);
        afterCommit(() -> template.convertAndSend("/topic/activity", (Object) payload));
    }

    /** Inside a transaction, publish only once the data is committed; outside one, publish immediately. */
    private static void afterCommit(Runnable publish) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { publish.run(); }
            });
        } else {
            publish.run();
        }
    }

    private static Map<String, Object> event(String type, Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("event", type);
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        m.put("timestamp", Instant.now());
        return m;
    }
}
