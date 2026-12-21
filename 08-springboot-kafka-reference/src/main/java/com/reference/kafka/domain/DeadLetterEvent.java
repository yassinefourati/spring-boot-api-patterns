package com.reference.kafka.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "dead_letter_events")
public class DeadLetterEvent {

    public enum Status { NEW, REPLAYED, DISCARDED }

    @Id
    private UUID id;

    @Column(name = "original_topic", nullable = false)
    private String originalTopic;

    @Column(name = "dlt_topic", nullable = false)
    private String dltTopic;

    @Column(name = "dlt_partition", nullable = false)
    private int dltPartition;

    @Column(name = "dlt_offset", nullable = false)
    private long dltOffset;

    @Column(name = "message_key")
    private String messageKey;

    @Column(nullable = false, columnDefinition = "text")
    private String payload;

    @Column(name = "event_type", length = 100)
    private String eventType;

    @Column(name = "exception_class", length = 500)
    private String exceptionClass;

    @Column(name = "exception_message", columnDefinition = "text")
    private String exceptionMessage;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.NEW;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "replay_count", nullable = false)
    private int replayCount;

    protected DeadLetterEvent() {}

    public DeadLetterEvent(String originalTopic, String dltTopic, int dltPartition, long dltOffset, String key,
                           String payload, String eventType, String exceptionClass, String exceptionMessage) {
        this.id = UUID.randomUUID();
        this.originalTopic = originalTopic;
        this.dltTopic = dltTopic;
        this.dltPartition = dltPartition;
        this.dltOffset = dltOffset;
        this.messageKey = key;
        this.payload = payload;
        this.eventType = eventType;
        this.exceptionClass = exceptionClass;
        this.exceptionMessage = exceptionMessage;
        this.receivedAt = Instant.now();
    }

    public void replayed() {
        if (status != Status.NEW) throw new IllegalStateException("Dead letter " + id + " is already " + status);
        status = Status.REPLAYED; replayCount++; resolvedAt = Instant.now();
    }

    public void discard() {
        if (status != Status.NEW) throw new IllegalStateException("Dead letter " + id + " is already " + status);
        status = Status.DISCARDED; resolvedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getOriginalTopic() { return originalTopic; }
    public String getDltTopic() { return dltTopic; }
    public int getDltPartition() { return dltPartition; }
    public long getDltOffset() { return dltOffset; }
    public String getMessageKey() { return messageKey; }
    public String getPayload() { return payload; }
    public String getEventType() { return eventType; }
    public String getExceptionClass() { return exceptionClass; }
    public String getExceptionMessage() { return exceptionMessage; }
    public Status getStatus() { return status; }
    public Instant getReceivedAt() { return receivedAt; }
    public Instant getResolvedAt() { return resolvedAt; }
    public int getReplayCount() { return replayCount; }
}
