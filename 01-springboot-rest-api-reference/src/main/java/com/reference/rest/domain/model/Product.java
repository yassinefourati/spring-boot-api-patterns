package com.reference.rest.domain.model;

import lombok.Builder;
import lombok.Getter;
import lombok.With;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Product domain model.
 * Contains business invariants and domain logic.
 */
@Getter
@Builder(toBuilder = true)
@With
public class Product implements java.io.Serializable {

    private final UUID id;
    private final String sku;
    private final String name;
    private final String description;
    private final BigDecimal price;
    private final Integer stockQuantity;
    private final String category;
    private final List<String> tags;
    private final boolean active;
    private final Instant createdAt;
    private final Instant updatedAt;
    private final UUID createdBy;
    private final UUID updatedBy;
    private final long version;

    public boolean isInStock() {
        return stockQuantity != null && stockQuantity > 0;
    }

    public boolean isLowStock(int threshold) {
        return stockQuantity != null && stockQuantity <= threshold;
    }

    public Product withReducedStock(int quantity) {
        if (quantity > stockQuantity) {
            throw new IllegalArgumentException(
                "Cannot reduce stock by %d; only %d available".formatted(quantity, stockQuantity));
        }
        return this.withStockQuantity(this.stockQuantity - quantity);
    }
}
