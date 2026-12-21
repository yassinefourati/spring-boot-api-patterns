package com.reference.webhook.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reference.webhook.domain.IncomingEvent;
import com.reference.webhook.domain.IncomingEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Receive pipeline for verified provider webhooks:
 *   1. store it (unique on source + provider id → retries from the provider are acknowledged, not re-processed);
 *   2. process it in a separate transaction — a processing bug never makes us reject (and lose) the event;
 *   3. failures are kept with the error and can be re-run with POST /api/webhooks/incoming-events/{id}/reprocess.
 * Processing here bridges provider events to our own outgoing events (e.g. Stripe payment → payment.processed).
 */
@Service
public class IncomingWebhookService {

    private static final Logger log = LoggerFactory.getLogger(IncomingWebhookService.class);

    public record Receipt(UUID id, boolean duplicate, boolean processed, String error) {}

    private final IncomingEventRepository events;
    private final EventPublisher publisher;
    private final TransactionTemplate tx;
    private final ObjectMapper json;

    public IncomingWebhookService(IncomingEventRepository events, EventPublisher publisher, TransactionTemplate tx, ObjectMapper json) {
        this.events = events;
        this.publisher = publisher;
        this.tx = tx;
        this.json = json;
    }

    public Receipt receive(String source, String externalId, String eventType, String payload) {
        JsonNode body = parse(payload);   // reject non-JSON before storing
        var existing = events.findBySourceAndExternalId(source, externalId);
        if (existing.isPresent()) return new Receipt(existing.get().getId(), true, existing.get().isProcessed(), existing.get().getError());

        IncomingEvent stored;
        try {
            stored = tx.execute(s -> events.save(new IncomingEvent(source, externalId, eventType, payload)));
        } catch (DataIntegrityViolationException race) {   // same delivery arrived twice concurrently
            IncomingEvent other = events.findBySourceAndExternalId(source, externalId).orElseThrow();
            return new Receipt(other.getId(), true, other.isProcessed(), other.getError());
        }
        return process(stored.getId(), body);
    }

    public Receipt reprocess(UUID id) {
        IncomingEvent e = events.findById(id).orElseThrow(() -> new NoSuchElementException("Incoming event not found: " + id));
        if (e.isProcessed()) throw new IllegalStateException("Event " + id + " was already processed");
        return process(id, parse(e.getPayload()));
    }

    public Page<Map<String, Object>> list(String source, int page, int size) {
        PageRequest p = PageRequest.of(page, size);
        return (source == null ? events.findAllByOrderByReceivedAtDesc(p) : events.findBySourceOrderByReceivedAtDesc(source, p))
            .map(IncomingWebhookService::view);
    }

    public Map<String, Object> find(UUID id) {
        IncomingEvent e = events.findById(id).orElseThrow(() -> new NoSuchElementException("Incoming event not found: " + id));
        Map<String, Object> v = view(e);
        v.put("payload", e.getPayload());
        return v;
    }

    private Receipt process(UUID id, JsonNode body) {
        try {
            return tx.execute(s -> {
                IncomingEvent e = events.findById(id).orElseThrow();
                route(e.getSource(), e.getEventType(), body);
                e.markProcessed();
                return new Receipt(e.getId(), false, true, null);
            });
        } catch (RuntimeException ex) {
            log.warn("Processing incoming {} failed: {}", id, ex.getMessage());
            String error = ex.getClass().getSimpleName() + ": " + ex.getMessage();
            tx.executeWithoutResult(s -> events.findById(id).ifPresent(e -> e.markFailed(error)));
            return new Receipt(id, false, false, error);
        }
    }

    /** Provider event → our own outgoing event. Unknown types are stored and marked processed (nothing to do). */
    private void route(String source, String type, JsonNode body) {
        switch (source + ":" + type) {
            case "github:push" -> publisher.publish("repository.pushed", Map.of(
                "repository", body.path("repository").path("full_name").asText(""),
                "ref", body.path("ref").asText(""),
                "commits", body.path("commits").size()));
            case "github:pull_request" -> publisher.publish("repository.pull_request", Map.of(
                "repository", body.path("repository").path("full_name").asText(""),
                "action", body.path("action").asText(""),
                "number", body.path("number").asInt()));
            case "stripe:payment_intent.succeeded" -> publisher.publish("payment.processed", stripeAmount(body));
            case "stripe:charge.refunded" -> publisher.publish("payment.refunded", stripeAmount(body));
            default -> log.debug("No handler for {}:{} — stored only", source, type);
        }
    }

    private static Map<String, Object> stripeAmount(JsonNode body) {
        JsonNode obj = body.path("data").path("object");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("providerId", obj.path("id").asText(""));
        m.put("amount", obj.path("amount").asLong());
        m.put("currency", obj.path("currency").asText(""));
        return m;
    }

    JsonNode parse(String payload) {
        try {
            JsonNode node = json.readTree(payload);
            if (node == null || !node.isObject()) throw new IllegalArgumentException("Payload must be a JSON object");
            return node;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalArgumentException("Payload is not valid JSON");
        }
    }

    static Map<String, Object> view(IncomingEvent e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.getId());
        m.put("source", e.getSource());
        m.put("externalId", e.getExternalId());
        m.put("eventType", e.getEventType());
        m.put("processed", e.isProcessed());
        m.put("attempts", e.getAttempts());
        m.put("error", e.getError());
        m.put("receivedAt", e.getReceivedAt());
        m.put("processedAt", e.getProcessedAt());
        return m;
    }
}
