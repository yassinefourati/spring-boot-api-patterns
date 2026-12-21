package com.reference.kafka.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "kafka_event_log")
public class EventLogEntry {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String topic;

    @Column(name = "partition_num")
    private Integer partition;

    @Column(name = "offset_num")
    private Long offset;

    @Column(name = "event_id")
    private UUID eventId;

    @Column(name = "message_key")
    private String messageKey;

    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;

    @Column(name = "event_version", nullable = false)
    private int eventVersion;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private String payload;

    @Column(name = "consumer_group")
    private String consumerGroup;

    @Column(nullable = false, length = 30)
    private String status;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    protected EventLogEntry() {}

    public EventLogEntry(String topic, int partition, long offset, UUID eventId, String key, String eventType,
                         int eventVersion, String payload, String consumerGroup, String status) {
        this.id = UUID.randomUUID();
        this.topic = topic;
        this.partition = partition;
        this.offset = offset;
        this.eventId = eventId;
        this.messageKey = key;
        this.eventType = eventType;
        this.eventVersion = eventVersion;
        this.payload = payload;
        this.consumerGroup = consumerGroup;
        this.status = status;
        this.receivedAt = Instant.now();
        this.processedAt = receivedAt;
    }

    public UUID getId() { return id; }
    public String getTopic() { return topic; }
    public Integer getPartition() { return partition; }
    public Long getOffset() { return offset; }
    public UUID getEventId() { return eventId; }
    public String getMessageKey() { return messageKey; }
    public String getEventType() { return eventType; }
    public int getEventVersion() { return eventVersion; }
    public String getPayload() { return payload; }
    public String getConsumerGroup() { return consumerGroup; }
    public String getStatus() { return status; }
    public Instant getReceivedAt() { return receivedAt; }
}
