package com.reference.kafka.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "orders")
public class Order {

    public enum Status { CREATED, CONFIRMED, PAID, REJECTED }

    @Id
    private UUID id;

    @Column(name = "customer_id", nullable = false, length = 100)
    private String customerId;

    @Column(name = "total_cents", nullable = false)
    private long totalCents;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected Order() {}

    public Order(String customerId, long totalCents, String currency) {
        this.id = UUID.randomUUID();
        this.customerId = customerId;
        this.totalCents = totalCents;
        this.currency = currency;
        this.status = Status.CREATED;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    /** Called by the consumer of order.created once downstream checks pass. Idempotent. */
    public void confirm() { if (status == Status.CREATED) move(Status.CONFIRMED); }

    public void reject() { if (status == Status.CREATED) move(Status.REJECTED); }

    /** Called by the consumer of payment.completed. Idempotent. */
    public void markPaid() {
        if (status == Status.REJECTED) throw new IllegalStateException("Order " + id + " was rejected and cannot be paid");
        if (status != Status.PAID) move(Status.PAID);
    }

    private void move(Status next) { this.status = next; this.updatedAt = Instant.now(); }

    public UUID getId() { return id; }
    public String getCustomerId() { return customerId; }
    public long getTotalCents() { return totalCents; }
    public String getCurrency() { return currency; }
    public Status getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
