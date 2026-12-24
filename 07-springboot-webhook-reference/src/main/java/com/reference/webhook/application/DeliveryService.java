package com.reference.webhook.application;

import com.reference.webhook.domain.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.*;

/** Read models plus operator actions: redeliver, retry from the dead-letter queue, purge. */
@Service
public class DeliveryService {

    private final WebhookDeliveryRepository deliveries;
    private final DeadLetterRepository deadLetters;
    private final WebhookEndpointRepository endpoints;
    private final DeliveryWorker worker;
    private final WebhookProperties props;

    public DeliveryService(WebhookDeliveryRepository deliveries, DeadLetterRepository deadLetters,
                           WebhookEndpointRepository endpoints, DeliveryWorker worker, WebhookProperties props) {
        this.deliveries = deliveries;
        this.deadLetters = deadLetters;
        this.endpoints = endpoints;
        this.worker = worker;
        this.props = props;
    }

    @Transactional(readOnly = true)
    public Page<Map<String, Object>> search(UUID endpointId, UUID eventId, WebhookDelivery.Status status, int page, int size) {
        Specification<WebhookDelivery> spec = Specification.unrestricted();
        if (endpointId != null) spec = spec.and((r, q, cb) -> cb.equal(r.get("endpointId"), endpointId));
        if (eventId != null) spec = spec.and((r, q, cb) -> cb.equal(r.get("eventId"), eventId));
        if (status != null) spec = spec.and((r, q, cb) -> cb.equal(r.get("status"), status));
        return deliveries.findAll(spec, PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt")))
            .map(DeliveryService::view);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> find(UUID id) {
        Map<String, Object> v = view(get(id));
        v.put("payload", get(id).getPayload());
        return v;
    }

    @Transactional(readOnly = true)
    public Map<String, Long> stats() {
        Map<String, Long> m = new TreeMap<>();
        for (WebhookDelivery.Status s : WebhookDelivery.Status.values()) m.put(s.name(), 0L);
        deliveries.countByStatus().forEach(row -> m.put(row[0].toString(), (Long) row[1]));
        m.put("DLQ", deadLetters.count());
        return m;
    }

    /** Sends the same event (same event id, so receivers can de-duplicate) again as a new delivery; the original row is kept. */
    @Transactional
    public Map<String, Object> redeliver(UUID deliveryId) {
        WebhookDelivery original = get(deliveryId);
        requireEndpoint(original.getEndpointId());
        WebhookDelivery copy = deliveries.save(new WebhookDelivery(original.getEventId(), original.getEndpointId(),
            original.getEventType(), original.getPayload(), props.delivery().maxAttempts()));
        kickAfterCommit();
        return view(copy);
    }

    // ── Dead-letter queue ────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public Page<Map<String, Object>> deadLetters(UUID endpointId, int page, int size) {
        PageRequest p = PageRequest.of(page, size);
        Page<DeadLetter> result = endpointId == null ? deadLetters.findAllByOrderByFailedAtDesc(p)
                                                     : deadLetters.findByEndpointIdOrderByFailedAtDesc(endpointId, p);
        return result.map(DeliveryService::view);
    }

    @Transactional
    public Map<String, Object> retryDeadLetter(UUID id) {
        DeadLetter dl = deadLetters.findById(id).orElseThrow(() -> new NoSuchElementException("Dead letter not found: " + id));
        WebhookDelivery fresh = requeue(dl);
        kickAfterCommit();
        return view(fresh);
    }

    @Transactional
    public int retryAllDeadLetters(UUID endpointId) {
        List<DeadLetter> all = endpointId == null ? deadLetters.findAll() : deadLetters.findByEndpointId(endpointId);
        all.forEach(this::requeue);
        if (!all.isEmpty()) kickAfterCommit();
        return all.size();
    }

    @Transactional
    public void discardDeadLetter(UUID id) {
        if (!deadLetters.existsById(id)) throw new NoSuchElementException("Dead letter not found: " + id);
        deadLetters.deleteById(id);
    }

    private WebhookDelivery requeue(DeadLetter dl) {
        WebhookEndpoint endpoint = requireEndpoint(dl.getEndpointId());
        if (!endpoint.isActive()) throw new IllegalStateException("Endpoint " + endpoint.getId() + " is inactive — activate it before retrying");
        UUID eventId = deliveries.findById(dl.getDeliveryId()).map(WebhookDelivery::getEventId).orElseGet(UUID::randomUUID);
        WebhookDelivery fresh = deliveries.save(new WebhookDelivery(eventId, dl.getEndpointId(),
            dl.getEventType(), dl.getPayload(), props.delivery().maxAttempts()));
        deadLetters.delete(dl);
        return fresh;
    }

    private WebhookEndpoint requireEndpoint(UUID id) {
        return endpoints.findById(id).orElseThrow(() -> new NoSuchElementException("Webhook endpoint not found: " + id));
    }

    private WebhookDelivery get(UUID id) {
        return deliveries.findById(id).orElseThrow(() -> new NoSuchElementException("Delivery not found: " + id));
    }

    private void kickAfterCommit() {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { worker.kick(); }
        });
    }

    static Map<String, Object> view(WebhookDelivery d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.getId());
        m.put("eventId", d.getEventId());
        m.put("endpointId", d.getEndpointId());
        m.put("eventType", d.getEventType());
        m.put("status", d.getStatus());
        m.put("attempts", d.getAttemptCount());
        m.put("maxAttempts", d.getMaxAttempts());
        m.put("nextRetryAt", d.getNextRetryAt());
        m.put("lastResponseStatus", d.getLastResponseStatus());
        m.put("lastError", d.getLastError());
        m.put("durationMs", d.getDurationMs());
        m.put("createdAt", d.getCreatedAt());
        m.put("deliveredAt", d.getDeliveredAt());
        return m;
    }

    static Map<String, Object> view(DeadLetter d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.getId());
        m.put("deliveryId", d.getDeliveryId());
        m.put("endpointId", d.getEndpointId());
        m.put("eventType", d.getEventType());
        m.put("failureReason", d.getFailureReason());
        m.put("attempts", d.getAttemptCount());
        m.put("failedAt", d.getFailedAt());
        return m;
    }
}
