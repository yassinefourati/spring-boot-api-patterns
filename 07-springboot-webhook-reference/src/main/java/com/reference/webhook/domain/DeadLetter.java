package com.reference.webhook.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "webhook_dlq")
public class DeadLetter {

    @Id
    private UUID id;

    @Column(name = "delivery_id", nullable = false, unique = true)
    private UUID deliveryId;

    @Column(name = "endpoint_id", nullable = false)
    private UUID endpointId;

    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private String payload;

    @Column(name = "failure_reason", columnDefinition = "text")
    private String failureReason;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "failed_at", nullable = false)
    private Instant failedAt;

    protected DeadLetter() {}

    public DeadLetter(WebhookDelivery d) {
        this.id = UUID.randomUUID();
        this.deliveryId = d.getId();
        this.endpointId = d.getEndpointId();
        this.eventType = d.getEventType();
        this.payload = d.getPayload();
        this.failureReason = d.getLastError() != null ? d.getLastError()
            : "HTTP " + d.getLastResponseStatus();
        this.attemptCount = d.getAttemptCount();
        this.failedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getDeliveryId() { return deliveryId; }
    public UUID getEndpointId() { return endpointId; }
    public String getEventType() { return eventType; }
    public String getPayload() { return payload; }
    public String getFailureReason() { return failureReason; }
    public int getAttemptCount() { return attemptCount; }
    public Instant getFailedAt() { return failedAt; }
}
