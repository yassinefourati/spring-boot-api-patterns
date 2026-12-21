package com.reference.graphql.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "products")
@Getter @Setter
public class Product {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private String name;
    @Column(columnDefinition = "TEXT")
    private String description;
    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal price;
    @Column(nullable = false)
    private int stock;
    @Column(length = 100)
    private String category;
    @CreationTimestamp @Column(name = "created_at", updatable = false)
    private OffsetDateTime createdAt;
    @UpdateTimestamp @Column(name = "updated_at")
    private OffsetDateTime updatedAt;
    /** Optimistic lock: two orders racing for the last unit cannot both succeed. */
    @Version
    private long version;

    public void reserve(int quantity) {
        if (quantity > stock) {
            throw new BusinessRuleException("INSUFFICIENT_STOCK",
                "Only %d of '%s' in stock, %d requested".formatted(stock, name, quantity));
        }
        stock -= quantity;
    }

    public void release(int quantity) {
        stock += quantity;
    }
}
