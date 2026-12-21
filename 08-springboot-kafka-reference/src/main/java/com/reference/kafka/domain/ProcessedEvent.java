package com.reference.kafka.domain;

import jakarta.persistence.*;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Idempotency marker: (consumer group, event id) is inserted in the same transaction as the side effect. */
@Entity
@Table(name = "processed_events")
@IdClass(ProcessedEvent.Key.class)
public class ProcessedEvent {

    public static class Key implements Serializable {
        private String consumerGroup;
        private UUID eventId;

        public Key() {}
        public Key(String consumerGroup, UUID eventId) { this.consumerGroup = consumerGroup; this.eventId = eventId; }

        @Override public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(consumerGroup, k.consumerGroup) && Objects.equals(eventId, k.eventId);
        }
        @Override public int hashCode() { return Objects.hash(consumerGroup, eventId); }
    }

    @Id
    @Column(name = "consumer_group")
    private String consumerGroup;

    @Id
    @Column(name = "event_id")
    private UUID eventId;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    protected ProcessedEvent() {}

    public ProcessedEvent(String consumerGroup, UUID eventId) {
        this.consumerGroup = consumerGroup;
        this.eventId = eventId;
        this.processedAt = Instant.now();
    }
}
