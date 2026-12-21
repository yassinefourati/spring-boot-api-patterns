package com.reference.rest.infrastructure.adapter.in.web.controller;

import com.reference.rest.application.port.in.ProductUseCase;
import com.reference.rest.domain.model.Product;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.CreateProductRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.ProductFilterRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.UpdateProductRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.response.BulkOperationResponse;
import com.reference.rest.infrastructure.adapter.in.web.dto.response.PageResponse;
import com.reference.rest.infrastructure.adapter.in.web.dto.response.ProductResponse;
import com.reference.rest.infrastructure.adapter.in.web.mapper.ProductWebMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.UUID;
import java.util.Set;
import com.reference.rest.infrastructure.security.CurrentUser;
import com.reference.rest.domain.exception.BusinessException;

@Slf4j
@RestController
@RequestMapping("/api/v1/products")
@RequiredArgsConstructor
@Tag(name = "Products", description = "Product management endpoints")
public class ProductController {

    private static final Set<String> SORTABLE = Set.of("createdAt", "name", "price", "stockQuantity", "sku", "category");

    private final ProductUseCase productUseCase;
    private final ProductWebMapper productWebMapper;
    private final CurrentUser currentUser;

    // ==================== CREATE ====================

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
    @Operation(summary = "Create a new product", description = "Creates a product and returns it with assigned ID")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Product created successfully"),
        @ApiResponse(responseCode = "400", description = "Validation error"),
        @ApiResponse(responseCode = "409", description = "SKU already exists")
    })
    public ResponseEntity<ProductResponse> createProduct(
            @Valid @RequestBody CreateProductRequest request) {

        UUID userId = currentUser.requireId();
        Product product = productUseCase.createProduct(request, userId);
        ProductResponse response = productWebMapper.toResponse(product);
        return ResponseEntity
                .created(URI.create("/api/v1/products/" + product.getId()))
                .body(response);
    }

    // ==================== READ ====================

    @GetMapping
    @Operation(
        summary = "List products with filtering, pagination and sorting",
        description = "Returns a paginated list of products. Supports filtering by category, price range, stock status, and active flag."
    )
    public ResponseEntity<PageResponse<ProductResponse>> getProducts(
            @Valid ProductFilterRequest filter,
            @Parameter(description = "Page number (0-based)", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Number of items per page (max 100)", example = "20")
            @RequestParam(defaultValue = "20") int size,
            @Parameter(description = "Sort field", example = "name")
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @Parameter(description = "Sort direction", example = "desc")
            @RequestParam(defaultValue = "desc") String sortDir) {

        if (!SORTABLE.contains(sortBy)) {
            throw new BusinessException("INVALID_SORT", "sortBy must be one of " + SORTABLE);
        }
        size = Math.min(Math.max(size, 1), 100);
        page = Math.max(page, 0);
        Sort sort = Sort.by(sortDir.equalsIgnoreCase("asc") ? Sort.Direction.ASC : Sort.Direction.DESC, sortBy);
        Pageable pageable = PageRequest.of(page, size, sort);

        Page<Product> products = productUseCase.getProducts(filter, pageable);
        return ResponseEntity.ok(PageResponse.from(products, productWebMapper::toResponse));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get product by ID")
    public ResponseEntity<ProductResponse> getProductById(
            @PathVariable UUID id) {
        Product product = productUseCase.getProductById(id);
        return ResponseEntity.ok(productWebMapper.toResponse(product));
    }

    @GetMapping("/sku/{sku}")
    @Operation(summary = "Get product by SKU")
    public ResponseEntity<ProductResponse> getProductBySku(
            @PathVariable String sku) {
        Product product = productUseCase.getProductBySku(sku);
        return ResponseEntity.ok(productWebMapper.toResponse(product));
    }

    @GetMapping("/search")
    @Operation(summary = "Full-text search across products")
    public ResponseEntity<List<ProductResponse>> searchProducts(
            @RequestParam String q,
            @RequestParam(defaultValue = "10") int limit) {
        limit = Math.min(Math.max(limit, 1), 50);
        List<Product> products = productUseCase.searchProducts(q, limit);
        return ResponseEntity.ok(products.stream().map(productWebMapper::toResponse).toList());
    }

    // ==================== UPDATE ====================

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
    @Operation(summary = "Full product update (PUT - all fields required)")
    public ResponseEntity<ProductResponse> updateProduct(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateProductRequest request) {

        UUID userId = currentUser.requireId();
        Product product = productUseCase.updateProduct(id, request, userId);
        return ResponseEntity.ok(productWebMapper.toResponse(product));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
    @Operation(summary = "Partial product update (PATCH - only provided fields updated)")
    public ResponseEntity<ProductResponse> patchProduct(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateProductRequest request) {

        UUID userId = currentUser.requireId();
        Product product = productUseCase.patchProduct(id, request, userId);
        return ResponseEntity.ok(productWebMapper.toResponse(product));
    }

    // ==================== DELETE ====================

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Delete a product")
    @ApiResponse(responseCode = "204", description = "Product deleted successfully")
    public ResponseEntity<Void> deleteProduct(@PathVariable UUID id) {
        productUseCase.deleteProduct(id);
        return ResponseEntity.noContent().build();
    }

    // ==================== BULK OPERATIONS ====================

    @PostMapping("/bulk")
    @PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
    @Operation(summary = "Bulk create products", description = "Create multiple products in a single request (max 100)")
    public ResponseEntity<BulkOperationResponse<ProductResponse>> bulkCreateProducts(
            @Valid @RequestBody List<@Valid CreateProductRequest> requests) {

        if (requests.size() > 100) {
            throw new BusinessException("BULK_LIMIT_EXCEEDED",
                    "A bulk request can contain at most 100 products, but " + requests.size() + " were sent");
        }

        UUID userId = currentUser.requireId();
        List<Product> products = productUseCase.bulkCreateProducts(requests, userId);
        List<ProductResponse> responses = products.stream().map(productWebMapper::toResponse).toList();

        return ResponseEntity.status(HttpStatus.MULTI_STATUS).body(
                BulkOperationResponse.<ProductResponse>builder()
                        .total(requests.size())
                        .succeeded(responses.size())
                        .failed(0)
                        .results(responses)
                        .build()
        );
    }

    @DeleteMapping("/bulk")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Bulk delete products by IDs")
    public ResponseEntity<Void> bulkDeleteProducts(@RequestBody List<UUID> ids) {
        productUseCase.bulkDeleteProducts(ids);
        return ResponseEntity.noContent().build();
    }
}
