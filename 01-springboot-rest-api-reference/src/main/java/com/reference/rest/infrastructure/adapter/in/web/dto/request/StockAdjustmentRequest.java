package com.reference.rest.infrastructure.adapter.in.web.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import lombok.Data;

@Data
@Schema(description = "Request to adjust product stock quantity")
public class StockAdjustmentRequest {

    @NotNull(message = "Quantity is required")
    @Schema(description = "Positive to add stock, negative to remove stock", example = "10")
    private Integer quantity;

    @NotBlank(message = "Reason is required")
    @Size(max = 500, message = "Reason must not exceed 500 characters")
    @Schema(example = "Received 10 units from supplier invoice #INV-2024-001")
    private String reason;

    @Schema(description = "Type of adjustment", example = "RECEIPT", allowableValues = {"RECEIPT","SALE","RETURN","ADJUSTMENT","DAMAGE"})
    private String type = "ADJUSTMENT";
}
