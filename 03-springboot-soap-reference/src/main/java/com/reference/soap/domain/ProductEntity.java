package com.reference.soap.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity @Table(name = "products") @Getter @Setter
public class ProductEntity {
    @Id @GeneratedValue(strategy = GenerationType.UUID) private UUID id;
    @Column(nullable = false) private String name;
    @Column(columnDefinition = "TEXT") private String description;
    @Column(nullable = false, precision = 19, scale = 4) private BigDecimal price;
    @Column(nullable = false) private int stock;
    @CreationTimestamp @Column(name = "created_at", updatable = false) private OffsetDateTime createdAt;
    @Version private long version;

    public void changeStock(int delta) {
        if (stock + delta < 0) {
            throw new BusinessRuleException("INSUFFICIENT_STOCK",
                "Only %d of '%s' in stock, %d requested".formatted(stock, name, -delta));
        }
        stock += delta;
    }
}
