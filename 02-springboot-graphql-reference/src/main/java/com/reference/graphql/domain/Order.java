package com.reference.graphql.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Relations are stored as ids; GraphQL resolves them in batches (see RelationsController). */
@Entity
@Table(name = "orders")
@Getter @Setter
public class Order {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private OrderStatus status = OrderStatus.PENDING;
    @Column(name = "total_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal totalAmount = BigDecimal.ZERO;
    @CreationTimestamp @Column(name = "created_at", updatable = false)
    private OffsetDateTime createdAt;
    @UpdateTimestamp @Column(name = "updated_at")
    private OffsetDateTime updatedAt;
    @Version
    private long version;

    public void moveTo(OrderStatus target) {
        if (!status.canMoveTo(target)) {
            throw new BusinessRuleException("INVALID_TRANSITION",
                "Cannot move order from %s to %s (allowed: %s)".formatted(status, target, status.next()));
        }
        status = target;
    }
}
