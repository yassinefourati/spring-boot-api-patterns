package com.reference.webhook.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reference.webhook.domain.WebhookDelivery;
import com.reference.webhook.domain.WebhookDeliveryRepository;
import com.reference.webhook.domain.WebhookEndpoint;
import com.reference.webhook.domain.WebhookEndpointRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Fan-out: one event → one PENDING delivery row per subscribed, active endpoint, written in the
 * caller's transaction (so a business change and its webhooks commit or roll back together —
 * the outbox pattern). The worker is nudged after commit; the poller picks up anything missed.
 */
@Service
public class EventPublisher {

    private final WebhookEndpointRepository endpoints;
    private final WebhookDeliveryRepository deliveries;
    private final DeliveryWorker worker;
    private final ObjectMapper json;
    private final WebhookProperties props;

    public EventPublisher(WebhookEndpointRepository endpoints, WebhookDeliveryRepository deliveries,
                          DeliveryWorker worker, ObjectMapper json, WebhookProperties props) {
        this.endpoints = endpoints;
        this.deliveries = deliveries;
        this.worker = worker;
        this.json = json;
        this.props = props;
    }

    public record Published(UUID eventId, String type, int deliveries) {}

    @Transactional
    public Published publish(String type, Map<String, Object> data) {
        if (type == null || !EndpointService.EVENT_TYPE.matcher(type).matches())
            throw new IllegalArgumentException("Invalid event type '" + type + "' (expected e.g. order.completed)");
        UUID eventId = UUID.randomUUID();
        String envelope = envelope(eventId, type, data);
        List<WebhookEndpoint> targets = endpoints.findActiveSubscribers(type);
        targets.forEach(e -> deliveries.save(
            new WebhookDelivery(eventId, e.getId(), type, envelope, props.delivery().maxAttempts())));
        if (!targets.isEmpty()) afterCommit(worker::kick);
        return new Published(eventId, type, targets.size());
    }

    /** Sends a "ping" to one endpoint (even if it is not subscribed to it) — used by the "test" button. */
    @Transactional
    public Published ping(WebhookEndpoint endpoint) {
        UUID eventId = UUID.randomUUID();
        String envelope = envelope(eventId, "webhook.ping", Map.of("endpointId", endpoint.getId(), "message", "Hello from webhook-reference"));
        deliveries.save(new WebhookDelivery(eventId, endpoint.getId(), "webhook.ping", envelope, 1));
        afterCommit(worker::kick);
        return new Published(eventId, "webhook.ping", 1);
    }

    private String envelope(UUID eventId, String type, Map<String, Object> data) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", eventId);
        m.put("type", type);
        m.put("apiVersion", "2024-01-01");
        m.put("createdAt", Instant.now());
        m.put("data", data == null ? Map.of() : data);
        try {
            return json.writeValueAsString(m);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Event data is not serializable to JSON");
        }
    }

    private static void afterCommit(Runnable r) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { r.run(); }
            });
        } else {
            r.run();
        }
    }
}
