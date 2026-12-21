package com.reference.sse.application;

import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
public class NotificationService {

    private final SseHub hub;
    private final AuditService audit;

    public NotificationService(SseHub hub, AuditService audit) {
        this.hub = hub;
        this.audit = audit;
    }

    /** username == null → broadcast to everyone on the notifications stream. */
    public Map<String, Object> send(String from, String username, String level, String message) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", UUID.randomUUID().toString());
        payload.put("level", level);
        payload.put("message", message);
        payload.put("from", from);
        payload.put("to", username == null ? "*" : username);
        payload.put("timestamp", Instant.now());
        SseHub.StoredEvent event = hub.publish(Channel.NOTIFICATIONS, "notification", payload, username);
        audit.record(from, "NOTIFICATION_SENT", "notification", payload.get("id").toString(),
            Map.of("level", level, "to", payload.get("to")));
        Map<String, Object> result = new LinkedHashMap<>(payload);
        result.put("eventId", event.id());
        result.put("deliveredTo", hub.count(Channel.NOTIFICATIONS, username));
        return result;
    }
}
