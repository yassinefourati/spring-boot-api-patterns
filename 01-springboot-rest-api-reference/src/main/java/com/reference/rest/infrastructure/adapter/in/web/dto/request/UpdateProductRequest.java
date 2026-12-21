package com.reference.rest.infrastructure.adapter.in.web.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
@Schema(description = "Request payload for updating a product (all fields optional for PATCH)")
public class UpdateProductRequest {

    @Size(min = 2, max = 255)
    private String name;

    @Size(max = 5000)
    private String description;

    @DecimalMin(value = "0.00", inclusive = false)
    @DecimalMax(value = "9999999.99")
    private BigDecimal price;

    @Min(0)
    private Integer stockQuantity;

    @Size(max = 100)
    private String category;

    @Size(max = 20)
    private List<@Size(max = 50) String> tags;

    private Boolean active;
}
