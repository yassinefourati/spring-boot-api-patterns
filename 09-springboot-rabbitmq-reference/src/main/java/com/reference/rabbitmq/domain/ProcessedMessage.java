package com.reference.rabbitmq.domain;

import jakarta.persistence.*;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

@Entity
@Table(name = "processed_messages")
@IdClass(ProcessedMessage.Key.class)
public class ProcessedMessage {

    public static class Key implements Serializable {
        private String queueName;
        private String messageId;

        public Key() {}
        public Key(String queueName, String messageId) { this.queueName = queueName; this.messageId = messageId; }

        @Override public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(queueName, k.queueName) && Objects.equals(messageId, k.messageId);
        }
        @Override public int hashCode() { return Objects.hash(queueName, messageId); }
    }

    @Id @Column(name = "queue_name")
    private String queueName;

    @Id @Column(name = "message_id")
    private String messageId;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    protected ProcessedMessage() {}

    public ProcessedMessage(String queueName, String messageId) {
        this.queueName = queueName;
        this.messageId = messageId;
        this.processedAt = Instant.now();
    }
}
