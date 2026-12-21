package com.reference.grpc.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity @Table(name = "products") @Getter @Setter
public class ProductEntity {
    @Id @GeneratedValue(strategy = GenerationType.UUID) private UUID id;
    @Column(nullable = false, unique = true, length = 100) private String sku;
    @Column(nullable = false) private String name;
    @Column(columnDefinition = "TEXT") private String description;
    /** Stored as NUMERIC(19,4) dollars; the API exposes integer cents. */
    @Column(nullable = false, precision = 19, scale = 4) private BigDecimal price;
    @Column(nullable = false) private int stock;
    @Column(length = 100) private String category;
    @CreationTimestamp @Column(name = "created_at", updatable = false) private OffsetDateTime createdAt;
    @UpdateTimestamp @Column(name = "updated_at") private OffsetDateTime updatedAt;
    @Version private long version;

    public long priceCents() {
        return price.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact();
    }

    public void priceCents(long cents) {
        price = BigDecimal.valueOf(cents).movePointLeft(2);
    }
}
