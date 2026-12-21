package com.reference.rabbitmq.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "message_log")
public class MessageLog {

    public enum Status { PROCESSED, DUPLICATE, RETRYING, PARKED }

    @Id
    private UUID id;

    private String exchange;

    @Column(name = "routing_key")
    private String routingKey;

    @Column(name = "queue_name")
    private String queueName;

    @Column(name = "message_id")
    private String messageId;

    @Column(name = "message_type", length = 100)
    private String messageType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Status status;

    @Column(nullable = false)
    private int attempt;

    @Column(name = "error_message", columnDefinition = "text")
    private String errorMessage;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    protected MessageLog() {}

    public MessageLog(String exchange, String routingKey, String queueName, String messageId, String messageType,
                      String payload, Status status, int attempt, String errorMessage) {
        this.id = UUID.randomUUID();
        this.exchange = exchange;
        this.routingKey = routingKey;
        this.queueName = queueName;
        this.messageId = messageId;
        this.messageType = messageType;
        this.payload = payload;
        this.status = status;
        this.attempt = attempt;
        this.errorMessage = errorMessage;
        this.receivedAt = Instant.now();
        this.processedAt = status == Status.PROCESSED ? receivedAt : null;
    }

    public UUID getId() { return id; }
    public String getExchange() { return exchange; }
    public String getRoutingKey() { return routingKey; }
    public String getQueueName() { return queueName; }
    public String getMessageId() { return messageId; }
    public String getMessageType() { return messageType; }
    public String getPayload() { return payload; }
    public Status getStatus() { return status; }
    public int getAttempt() { return attempt; }
    public String getErrorMessage() { return errorMessage; }
    public Instant getReceivedAt() { return receivedAt; }
}
