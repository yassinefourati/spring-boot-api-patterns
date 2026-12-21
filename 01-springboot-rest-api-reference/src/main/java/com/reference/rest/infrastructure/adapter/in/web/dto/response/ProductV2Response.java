package com.reference.rest.infrastructure.adapter.in.web.dto.response;

import com.reference.rest.domain.model.Product;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * v2 representation: price and stock are grouped into nested objects and money carries a currency.
 * v1 clients are unaffected because v1 keeps its flat {@link ProductResponse}.
 */
@Schema(description = "Product (API v2)")
public record ProductV2Response(
    UUID id, String sku, String name, String description, String category, List<String> tags,
    Pricing pricing, Inventory inventory, boolean active, Instant createdAt, Instant updatedAt
) {
    public record Pricing(BigDecimal amount, String currency) {}
    public record Inventory(int quantity, boolean inStock, boolean lowStock) {}

    public static ProductV2Response from(Product p, int lowStockThreshold) {
        int qty = p.getStockQuantity() == null ? 0 : p.getStockQuantity();
        return new ProductV2Response(p.getId(), p.getSku(), p.getName(), p.getDescription(), p.getCategory(),
            p.getTags() == null ? List.of() : p.getTags(),
            new Pricing(p.getPrice(), "USD"),
            new Inventory(qty, p.isInStock(), p.isLowStock(lowStockThreshold)),
            p.isActive(), p.getCreatedAt(), p.getUpdatedAt());
    }
}
