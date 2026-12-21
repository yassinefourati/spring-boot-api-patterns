package com.reference.rest.infrastructure.adapter.in.web.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import lombok.Data;

import java.math.BigDecimal;

@Data
@Schema(description = "Filter parameters for product listing")
public class ProductFilterRequest {

    @Schema(description = "Filter by active status", example = "true")
    private Boolean active;

    @Schema(description = "Filter by category (case-insensitive)", example = "Electronics")
    @Size(max = 100)
    private String category;

    @Schema(description = "Minimum price (inclusive)", example = "100.00")
    @DecimalMin(value = "0.00", message = "Min price must not be negative")
    private BigDecimal minPrice;

    @Schema(description = "Maximum price (inclusive)", example = "2000.00")
    @DecimalMin(value = "0.00", message = "Max price must not be negative")
    private BigDecimal maxPrice;

    @Schema(description = "Filter to only in-stock (true) or out-of-stock (false) products")
    private Boolean inStock;

    @Schema(description = "Search term applied to name and description")
    @Size(max = 255)
    private String search;

    @AssertTrue(message = "minPrice must not be greater than maxPrice")
    @Schema(hidden = true)
    public boolean isPriceRangeValid() {
        return minPrice == null || maxPrice == null || minPrice.compareTo(maxPrice) <= 0;
    }
}
