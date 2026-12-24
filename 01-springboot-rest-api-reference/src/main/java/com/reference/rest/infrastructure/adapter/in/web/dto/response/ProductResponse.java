package com.reference.rest.infrastructure.adapter.in.web.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Product response payload")
public class ProductResponse {

    @Schema(description = "Unique product identifier")
    private UUID id;

    @Schema(description = "Stock-keeping unit", example = "LAPTOP-001")
    private String sku;

    @Schema(description = "Product name")
    private String name;

    @Schema(description = "Product description")
    private String description;

    @Schema(description = "Product price")
    private BigDecimal price;

    @Schema(description = "Available stock")
    private Integer stockQuantity;

    @Schema(description = "Whether product is in stock")
    private Boolean inStock;

    @Schema(description = "Product category")
    private String category;

    @Schema(description = "Product tags")
    private List<String> tags;

    @Schema(description = "Whether product is active/visible")
    private Boolean active;

    @Schema(description = "Creation timestamp")
    private Instant createdAt;

    @Schema(description = "Last update timestamp")
    private Instant updatedAt;

    @Schema(description = "Optimistic lock version")
    private Long version;
}
