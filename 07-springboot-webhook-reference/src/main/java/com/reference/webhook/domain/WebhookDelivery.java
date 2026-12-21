package com.reference.webhook.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * One event sent to one endpoint, with its retry state.
 *   PENDING ──claim──▶ IN_PROGRESS ──2xx──▶ SUCCEEDED
 *      ▲                    │
 *      └──retryable error───┤
 *                           └──non-retryable / attempts exhausted──▶ DEAD (+ row in webhook_dlq)
 */
@Entity
@Table(name = "webhook_deliveries")
public class WebhookDelivery {

    public enum Status { PENDING, IN_PROGRESS, SUCCEEDED, DEAD }

    @Id
    private UUID id;

    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    @Column(name = "endpoint_id", nullable = false)
    private UUID endpointId;

    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Status status = Status.PENDING;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts;

    @Column(name = "next_retry_at")
    private Instant nextRetryAt;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "last_response_status")
    private Integer lastResponseStatus;

    @Column(name = "last_response_body", columnDefinition = "text")
    private String lastResponseBody;

    @Column(name = "last_error", columnDefinition = "text")
    private String lastError;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    protected WebhookDelivery() {}

    public WebhookDelivery(UUID eventId, UUID endpointId, String eventType, String payload, int maxAttempts) {
        this.id = UUID.randomUUID();
        this.eventId = eventId;
        this.endpointId = endpointId;
        this.eventType = eventType;
        this.payload = payload;
        this.maxAttempts = maxAttempts;
        this.createdAt = Instant.now();
        this.nextRetryAt = createdAt;
    }

    public void recordSuccess(int httpStatus, String body, long durationMs) {
        this.attemptCount++;
        this.status = Status.SUCCEEDED;
        this.lastResponseStatus = httpStatus;
        this.lastResponseBody = body;
        this.lastError = null;
        this.durationMs = durationMs;
        this.deliveredAt = Instant.now();
        this.lockedUntil = null;
        this.nextRetryAt = null;
    }

    /** @return true when the delivery is now DEAD (no more retries). */
    public boolean recordFailure(Integer httpStatus, String body, String error, long durationMs,
                                 boolean retryable, Instant nextAttempt) {
        this.attemptCount++;
        this.lastResponseStatus = httpStatus;
        this.lastResponseBody = body;
        this.lastError = error;
        this.durationMs = durationMs;
        this.lockedUntil = null;
        if (!retryable || attemptCount >= maxAttempts) {
            this.status = Status.DEAD;
            this.nextRetryAt = null;
            return true;
        }
        this.status = Status.PENDING;
        this.nextRetryAt = nextAttempt;
        return false;
    }

    public UUID getId() { return id; }
    public UUID getEventId() { return eventId; }
    public UUID getEndpointId() { return endpointId; }
    public String getEventType() { return eventType; }
    public String getPayload() { return payload; }
    public Status getStatus() { return status; }
    public int getAttemptCount() { return attemptCount; }
    public int getMaxAttempts() { return maxAttempts; }
    public Instant getNextRetryAt() { return nextRetryAt; }
    public Integer getLastResponseStatus() { return lastResponseStatus; }
    public String getLastResponseBody() { return lastResponseBody; }
    public String getLastError() { return lastError; }
    public Long getDurationMs() { return durationMs; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getDeliveredAt() { return deliveredAt; }
}
