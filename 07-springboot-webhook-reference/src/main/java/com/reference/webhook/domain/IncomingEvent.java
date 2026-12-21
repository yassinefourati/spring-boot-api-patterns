package com.reference.webhook.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/** A verified webhook received from a provider. (source, externalId) is unique → duplicates are ignored. */
@Entity
@Table(name = "incoming_webhook_events")
public class IncomingEvent {

    @Id
    private UUID id;

    @Column(nullable = false, length = 50)
    private String source;

    @Column(name = "external_id", nullable = false)
    private String externalId;

    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private String payload;

    @Column(name = "signature_valid", nullable = false)
    private boolean signatureValid;

    @Column(nullable = false)
    private boolean processed;

    @Column(nullable = false)
    private int attempts;

    @Column(columnDefinition = "text")
    private String error;

    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    protected IncomingEvent() {}

    public IncomingEvent(String source, String externalId, String eventType, String payload) {
        this.id = UUID.randomUUID();
        this.source = source;
        this.externalId = externalId;
        this.eventType = eventType;
        this.payload = payload;
        this.signatureValid = true;   // only verified requests are stored
        this.receivedAt = Instant.now();
    }

    public void markProcessed() { attempts++; processed = true; error = null; processedAt = Instant.now(); }
    public void markFailed(String error) { attempts++; processed = false; this.error = error; }

    public UUID getId() { return id; }
    public String getSource() { return source; }
    public String getExternalId() { return externalId; }
    public String getEventType() { return eventType; }
    public String getPayload() { return payload; }
    public boolean isProcessed() { return processed; }
    public int getAttempts() { return attempts; }
    public String getError() { return error; }
    public Instant getReceivedAt() { return receivedAt; }
    public Instant getProcessedAt() { return processedAt; }
}
