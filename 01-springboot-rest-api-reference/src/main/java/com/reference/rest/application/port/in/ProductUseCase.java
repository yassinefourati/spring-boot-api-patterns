package com.reference.rest.application.port.in;

import com.reference.rest.domain.model.Product;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.CreateProductRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.ProductFilterRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.UpdateProductRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.UUID;

/**
 * Input port for Product use cases.
 * Defines the contract for the application layer.
 */
public interface ProductUseCase {

    Product createProduct(CreateProductRequest request, UUID createdBy);

    Product getProductById(UUID id);

    Product getProductBySku(String sku);

    Page<Product> getProducts(ProductFilterRequest filter, Pageable pageable);

    List<Product> searchProducts(String query, int limit);

    Product updateProduct(UUID id, UpdateProductRequest request, UUID updatedBy);

    Product patchProduct(UUID id, UpdateProductRequest request, UUID updatedBy);

    void deleteProduct(UUID id);

    List<Product> bulkCreateProducts(List<CreateProductRequest> requests, UUID createdBy);

    void bulkDeleteProducts(List<UUID> ids);
}
