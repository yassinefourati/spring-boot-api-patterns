package com.reference.soap.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity @Table(name = "orders") @Getter @Setter
public class OrderEntity {
    @Id @GeneratedValue(strategy = GenerationType.UUID) private UUID id;
    @Column(name = "customer_id", nullable = false) private UUID customerId;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private OrderState status = OrderState.PENDING;
    @Column(nullable = false, precision = 19, scale = 4) private BigDecimal total = BigDecimal.ZERO;
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    private List<OrderLineEntity> lines = new ArrayList<>();
    @CreationTimestamp @Column(name = "created_at", updatable = false) private OffsetDateTime createdAt;
    @UpdateTimestamp @Column(name = "updated_at") private OffsetDateTime updatedAt;
    @Version private long version;

    public void addLine(ProductEntity product, int quantity) {
        OrderLineEntity line = new OrderLineEntity();
        line.setOrder(this);
        line.setProductId(product.getId());
        line.setQuantity(quantity);
        line.setUnitPrice(product.getPrice());
        lines.add(line);
        total = total.add(product.getPrice().multiply(BigDecimal.valueOf(quantity)));
    }

    public void moveTo(OrderState target) {
        if (!status.next().contains(target)) {
            throw new BusinessRuleException("INVALID_TRANSITION",
                "Order cannot move from %s to %s (allowed: %s)".formatted(status, target, status.next()));
        }
        status = target;
    }
}
