package com.reference.rest.infrastructure.adapter.in.web.controller;

import com.reference.rest.application.port.in.ProductUseCase;
import com.reference.rest.domain.exception.InsufficientStockException;
import com.reference.rest.domain.exception.InvalidOperationException;
import com.reference.rest.domain.model.Product;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.StockAdjustmentRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.UpdateProductRequest;
import com.reference.rest.infrastructure.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Inventory operations. Concurrent adjustments are protected by the product's
 * optimistic-lock @Version: the losing request gets 409 "Concurrent Modification" and should retry.
 */
@RestController
@RequestMapping("/api/v1/products/{id}/stock")
@Validated
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Stock Management", description = "Inventory adjustment, reservation and release")
public class StockController {

    static final int LOW_STOCK_THRESHOLD = 10;

    private final ProductUseCase productUseCase;
    private final CurrentUser currentUser;

    public StockController(ProductUseCase productUseCase, CurrentUser currentUser) {
        this.productUseCase = productUseCase;
        this.currentUser = currentUser;
    }

    @GetMapping
    @Operation(summary = "Stock status")
    public ResponseEntity<Map<String, Object>> status(@PathVariable UUID id) {
        Product p = productUseCase.getProductById(id);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("productId", id);
        body.put("sku", p.getSku());
        body.put("quantity", p.getStockQuantity());
        body.put("inStock", p.isInStock());
        body.put("lowStock", p.isLowStock(LOW_STOCK_THRESHOLD));
        body.put("threshold", LOW_STOCK_THRESHOLD);
        return ResponseEntity.ok(body);
    }

    @PatchMapping("/adjust")
    @PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
    @Operation(summary = "Adjust stock", description = "Positive quantity adds stock, negative removes it. Stock can never go below zero.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Adjusted"),
        @ApiResponse(responseCode = "404", description = "Product not found"),
        @ApiResponse(responseCode = "409", description = "Concurrent modification, retry"),
        @ApiResponse(responseCode = "422", description = "Would make stock negative, or quantity is zero")
    })
    public ResponseEntity<Map<String, Object>> adjust(@PathVariable UUID id, @Valid @RequestBody StockAdjustmentRequest request) {
        if (request.getQuantity() == 0) {
            throw new InvalidOperationException("adjustStock", "Quantity must not be zero");
        }
        Product product = productUseCase.getProductById(id);
        int newStock = product.getStockQuantity() + request.getQuantity();
        if (newStock < 0) {
            throw new InsufficientStockException(id.toString(), Math.abs(request.getQuantity()), product.getStockQuantity());
        }
        Product updated = setStock(id, newStock);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("productId", id);
        body.put("previousStock", product.getStockQuantity());
        body.put("adjustment", request.getQuantity());
        body.put("currentStock", updated.getStockQuantity());
        body.put("type", request.getType());
        body.put("reason", request.getReason());
        body.put("lowStock", updated.isLowStock(LOW_STOCK_THRESHOLD));
        return ResponseEntity.ok(body);
    }

    @PostMapping("/reserve")
    @PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
    @Operation(summary = "Reserve stock for an order")
    public ResponseEntity<Map<String, Object>> reserve(@PathVariable UUID id,
                                                       @RequestParam @Positive int quantity,
                                                       @RequestParam @NotBlank String orderId) {
        Product product = productUseCase.getProductById(id);
        if (product.getStockQuantity() < quantity) {
            throw new InsufficientStockException(id.toString(), quantity, product.getStockQuantity());
        }
        Product updated = setStock(id, product.getStockQuantity() - quantity);
        return ResponseEntity.ok(Map.of("productId", id, "orderId", orderId, "reserved", quantity,
            "remaining", updated.getStockQuantity(), "status", "RESERVED"));
    }

    @PostMapping("/release")
    @PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
    @Operation(summary = "Release a reservation", description = "Returns reserved stock, e.g. when an order is cancelled.")
    public ResponseEntity<Map<String, Object>> release(@PathVariable UUID id,
                                                       @RequestParam @Positive int quantity,
                                                       @RequestParam @NotBlank String orderId) {
        Product product = productUseCase.getProductById(id);
        Product updated = setStock(id, product.getStockQuantity() + quantity);
        return ResponseEntity.ok(Map.of("productId", id, "orderId", orderId, "released", quantity,
            "currentStock", updated.getStockQuantity(), "status", "RELEASED"));
    }

    private Product setStock(UUID id, int quantity) {
        UpdateProductRequest update = new UpdateProductRequest();
        update.setStockQuantity(quantity);
        return productUseCase.updateProduct(id, update, currentUser.requireId());
    }
}
