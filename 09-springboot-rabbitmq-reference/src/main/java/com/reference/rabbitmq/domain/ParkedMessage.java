package com.reference.rabbitmq.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "parked_messages")
public class ParkedMessage {

    public enum Status { NEW, REPLAYED, DISCARDED }

    @Id
    private UUID id;

    @Column(name = "message_id")
    private String messageId;

    @Column(name = "original_exchange", nullable = false)
    private String originalExchange;

    @Column(name = "original_routing_key", nullable = false)
    private String originalRoutingKey;

    @Column(name = "original_queue")
    private String originalQueue;

    @Column(nullable = false, columnDefinition = "text")
    private String payload;

    @Column(name = "content_type", length = 100)
    private String contentType;

    @Column(columnDefinition = "text")
    private String reason;

    @Column(nullable = false)
    private int attempts;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.NEW;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    protected ParkedMessage() {}

    public ParkedMessage(String messageId, String originalExchange, String originalRoutingKey, String originalQueue,
                         String payload, String contentType, String reason, int attempts) {
        this.id = UUID.randomUUID();
        this.messageId = messageId;
        this.originalExchange = originalExchange;
        this.originalRoutingKey = originalRoutingKey;
        this.originalQueue = originalQueue;
        this.payload = payload;
        this.contentType = contentType;
        this.reason = reason;
        this.attempts = attempts;
        this.receivedAt = Instant.now();
    }

    public void replayed() {
        if (status != Status.NEW) throw new IllegalStateException("Parked message " + id + " is already " + status);
        status = Status.REPLAYED; resolvedAt = Instant.now();
    }

    public void discard() {
        if (status != Status.NEW) throw new IllegalStateException("Parked message " + id + " is already " + status);
        status = Status.DISCARDED; resolvedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getMessageId() { return messageId; }
    public String getOriginalExchange() { return originalExchange; }
    public String getOriginalRoutingKey() { return originalRoutingKey; }
    public String getOriginalQueue() { return originalQueue; }
    public String getPayload() { return payload; }
    public String getContentType() { return contentType; }
    public String getReason() { return reason; }
    public int getAttempts() { return attempts; }
    public Status getStatus() { return status; }
    public Instant getReceivedAt() { return receivedAt; }
    public Instant getResolvedAt() { return resolvedAt; }
}
