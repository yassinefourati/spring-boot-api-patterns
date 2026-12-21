package com.reference.rest.infrastructure.adapter.in.web.controller;

import com.reference.rest.application.port.in.ProductUseCase;
import com.reference.rest.domain.exception.BusinessException;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.ProductFilterRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.response.PageResponse;
import com.reference.rest.infrastructure.adapter.in.web.dto.response.ProductV2Response;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Set;
import java.util.UUID;

/**
 * Version 2 of the product read API (URI versioning).
 * Breaking changes go into a new version; v1 stays available until its announced sunset date.
 */
@RestController
@RequestMapping("/api/v2/products")
@Tag(name = "Products v2", description = "Product reads with nested pricing and inventory")
public class ProductV2Controller {

    private static final Set<String> SORTABLE = Set.of("createdAt", "name", "price", "stockQuantity", "sku");

    private final ProductUseCase productUseCase;

    public ProductV2Controller(ProductUseCase productUseCase) {
        this.productUseCase = productUseCase;
    }

    @GetMapping
    @Operation(summary = "List products (v2)")
    public ResponseEntity<PageResponse<ProductV2Response>> list(@Valid ProductFilterRequest filter,
                                                                @RequestParam(defaultValue = "0") int page,
                                                                @RequestParam(defaultValue = "20") int size,
                                                                @RequestParam(defaultValue = "createdAt") String sortBy,
                                                                @RequestParam(defaultValue = "desc") String sortDir) {
        if (!SORTABLE.contains(sortBy)) throw new BusinessException("INVALID_SORT", "sortBy must be one of " + SORTABLE);
        Sort sort = Sort.by("asc".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC, sortBy);
        var products = productUseCase.getProducts(filter, PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100), sort));
        return ResponseEntity.ok(PageResponse.from(products, p -> ProductV2Response.from(p, StockController.LOW_STOCK_THRESHOLD)));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get product (v2)")
    public ResponseEntity<ProductV2Response> get(@PathVariable UUID id) {
        return ResponseEntity.ok(ProductV2Response.from(productUseCase.getProductById(id), StockController.LOW_STOCK_THRESHOLD));
    }
}
