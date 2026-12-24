package com.reference.sse.application;

import com.reference.sse.domain.AuditEvent;
import com.reference.sse.domain.AuditEventRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Persists audit events, then streams them to AUDIT subscribers once the insert has committed. */
@Service
public class AuditService {

    private final AuditEventRepository repository;
    private final SseHub hub;

    public AuditService(AuditEventRepository repository, SseHub hub) {
        this.repository = repository;
        this.hub = hub;
    }

    @Transactional
    public Map<String, Object> record(String actor, String action, String resourceType, String resourceId,
                                      Map<String, Object> details) {
        if (action == null || !action.matches("[A-Z_]{2,100}"))
            throw new IllegalArgumentException("action must be 2-100 characters of A-Z or '_'");
        AuditEvent saved = repository.save(new AuditEvent(action, resourceType, resourceId, actor, details));
        Map<String, Object> view = view(saved);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { hub.publish(Channel.AUDIT, "audit", view, null); }
        });
        return view;
    }

    @Transactional(readOnly = true)
    public Page<Map<String, Object>> search(String actor, String action, Instant from, Instant to, int page, int size) {
        Specification<AuditEvent> spec = Specification.unrestricted();
        if (actor != null && !actor.isBlank()) spec = spec.and((r, q, cb) -> cb.equal(r.get("actor"), actor));
        if (action != null && !action.isBlank()) spec = spec.and((r, q, cb) -> cb.equal(r.get("eventType"), action));
        if (from != null) spec = spec.and((r, q, cb) -> cb.greaterThanOrEqualTo(r.get("createdAt"), from));
        if (to != null) spec = spec.and((r, q, cb) -> cb.lessThan(r.get("createdAt"), to));
        return repository.findAll(spec, PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"))).map(AuditService::view);
    }

    static Map<String, Object> view(AuditEvent e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.getId());
        m.put("actor", e.getActor());
        m.put("action", e.getEventType());
        m.put("resourceType", e.getResourceType());
        m.put("resourceId", e.getResourceId());
        m.put("resource", e.getResourceType() == null ? e.getResourceId() : e.getResourceType() + "/" + e.getResourceId());
        m.put("details", e.getDetails() == null ? Map.of() : e.getDetails());
        m.put("timestamp", e.getCreatedAt());
        return m;
    }
}
