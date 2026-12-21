package com.reference.kafka.api;

import com.reference.kafka.application.DeadLetterService;
import com.reference.kafka.application.OutboxPublisher;
import com.reference.kafka.domain.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

/** Operator view: outbox, consumer log, dead letters. ADMIN only (see SecurityConfig). */
@RestController
@RequestMapping("/api/kafka")
@Validated
@Tag(name = "Operations", description = "Outbox, consumer event log and dead-letter management (ADMIN)")
public class OperationsController {

    private final OutboxRepository outbox;
    private final OutboxPublisher publisher;
    private final EventLogRepository eventLog;
    private final DeadLetterService dlq;

    public OperationsController(OutboxRepository outbox, OutboxPublisher publisher, EventLogRepository eventLog, DeadLetterService dlq) {
        this.outbox = outbox;
        this.publisher = publisher;
        this.eventLog = eventLog;
        this.dlq = dlq;
    }

    // ── Outbox ───────────────────────────────────────────────────────────

    @GetMapping("/outbox")
    public Page<Map<String, Object>> outbox(@RequestParam(required = false) OutboxEvent.Status status,
                                            @RequestParam(defaultValue = "0") @Min(0) int page,
                                            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        PageRequest p = PageRequest.of(page, size);
        return (status == null ? outbox.findAllByOrderByCreatedAtDesc(p) : outbox.findByStatusOrderByCreatedAtDesc(status, p))
            .map(OperationsController::view);
    }

    @GetMapping("/outbox/stats")
    public Map<String, Long> outboxStats() {
        Map<String, Long> m = new LinkedHashMap<>();
        for (OutboxEvent.Status s : OutboxEvent.Status.values()) m.put(s.name(), outbox.countByStatus(s));
        return m;
    }

    @PostMapping("/outbox/{id}/retry")
    @Transactional
    @Operation(summary = "Put a FAILED outbox row back to PENDING")
    public Map<String, Object> retryOutbox(@PathVariable UUID id) {
        OutboxEvent e = outbox.findById(id).orElseThrow(() -> new NoSuchElementException("Outbox event not found: " + id));
        if (e.getStatus() != OutboxEvent.Status.FAILED) throw new IllegalStateException("Only FAILED events can be retried (is " + e.getStatus() + ")");
        e.requeue();
        publisher.kick();
        return view(e);
    }

    // ── Consumer log ─────────────────────────────────────────────────────

    @GetMapping("/event-log")
    @Operation(summary = "What consumers processed (PROCESSED) or skipped as duplicates (DUPLICATE)")
    public Page<Map<String, Object>> log(@RequestParam(required = false) String topic,
                                         @RequestParam(defaultValue = "0") @Min(0) int page,
                                         @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        PageRequest p = PageRequest.of(page, size);
        return (topic == null ? eventLog.findAllByOrderByReceivedAtDesc(p) : eventLog.findByTopicOrderByReceivedAtDesc(topic, p))
            .map(e -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("eventId", e.getEventId());
                m.put("topic", e.getTopic());
                m.put("position", e.getPartition() + "@" + e.getOffset());
                m.put("key", e.getMessageKey());
                m.put("eventType", e.getEventType());
                m.put("version", e.getEventVersion());
                m.put("consumerGroup", e.getConsumerGroup());
                m.put("status", e.getStatus());
                m.put("receivedAt", e.getReceivedAt());
                return m;
            });
    }

    // ── Dead letters ─────────────────────────────────────────────────────

    @GetMapping("/dlq")
    public Page<Map<String, Object>> dlq(@RequestParam(required = false) DeadLetterEvent.Status status,
                                         @RequestParam(defaultValue = "0") @Min(0) int page,
                                         @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return dlq.list(status, page, size);
    }

    @GetMapping("/dlq/stats")
    public Map<String, Map<String, Long>> dlqStats() { return dlq.stats(); }

    @GetMapping("/dlq/{id}")
    public Map<String, Object> deadLetter(@PathVariable UUID id) { return dlq.find(id); }

    @PostMapping("/dlq/{id}/replay")
    @Operation(summary = "Re-publish to the original topic (fix the cause first)")
    public ResponseEntity<Map<String, Object>> replay(@PathVariable UUID id) {
        return ResponseEntity.accepted().body(dlq.replay(id));
    }

    @PostMapping("/dlq/replay-all")
    public ResponseEntity<Map<String, Object>> replayAll(@RequestParam(required = false) String topic) {
        return ResponseEntity.accepted().body(Map.of("replayed", dlq.replayAll(topic)));
    }

    @PostMapping("/dlq/{id}/discard")
    public Map<String, Object> discard(@PathVariable UUID id) { return dlq.discard(id); }

    private static Map<String, Object> view(OutboxEvent e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.getId());
        m.put("topic", e.getTopic());
        m.put("key", e.getMessageKey());
        m.put("eventType", e.getEventType());
        m.put("version", e.getEventVersion());
        m.put("status", e.getStatus());
        m.put("attempts", e.getAttempts());
        m.put("lastError", e.getLastError());
        m.put("createdAt", e.getCreatedAt());
        m.put("publishedAt", e.getPublishedAt());
        return m;
    }
}
