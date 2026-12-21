package com.reference.rest.application.service;

import com.reference.rest.application.port.in.ProductUseCase;
import com.reference.rest.application.port.out.AuditLogPort;
import com.reference.rest.application.port.out.ProductRepository;
import com.reference.rest.domain.exception.DuplicateResourceException;
import com.reference.rest.domain.exception.ResourceNotFoundException;
import com.reference.rest.domain.model.Product;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.CreateProductRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.ProductFilterRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.UpdateProductRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProductService implements ProductUseCase {

    private final ProductRepository productRepository;
    private final AuditLogPort auditLogPort;

    @Override
    @Transactional
    @CacheEvict(value = "products", allEntries = true)
    public Product createProduct(CreateProductRequest request, UUID createdBy) {
        log.info("Creating product with SKU: {}", request.getSku());

        if (productRepository.existsBySku(request.getSku())) {
            throw new DuplicateResourceException("Product", "sku", request.getSku());
        }

        Product product = Product.builder()
                .sku(request.getSku())
                .name(request.getName())
                .description(request.getDescription())
                .price(request.getPrice())
                .stockQuantity(request.getStockQuantity())
                .category(request.getCategory())
                .tags(request.getTags())
                .active(true)
                .createdBy(createdBy)
                .updatedBy(createdBy)
                .build();

        Product saved = productRepository.save(product);

        auditLogPort.log("Product", saved.getId().toString(), "CREATE",
                null, saved, createdBy, null, null);

        log.info("Product created: {} ({})", saved.getId(), saved.getSku());
        return saved;
    }

    @Override
    @Cacheable(value = "products", key = "#id")
    public Product getProductById(UUID id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product", id));
    }

    @Override
    @Cacheable(value = "products", key = "'sku:' + #sku")
    public Product getProductBySku(String sku) {
        return productRepository.findBySku(sku)
                .orElseThrow(() -> new ResourceNotFoundException("Product", "sku", sku));
    }

    @Override
    public Page<Product> getProducts(ProductFilterRequest filter, Pageable pageable) {
        log.debug("Fetching products with filter: {}, pageable: {}", filter, pageable);
        return productRepository.findAll(filter, pageable);
    }

    @Override
    public List<Product> searchProducts(String query, int limit) {
        log.debug("Searching products: '{}' (limit: {})", query, limit);
        return productRepository.search(query, limit);
    }

    @Override
    @Transactional
    @CachePut(value = "products", key = "#id")
    @CacheEvict(value = "products", key = "'sku:' + #result.sku")
    public Product updateProduct(UUID id, UpdateProductRequest request, UUID updatedBy) {
        Product existing = getProductById(id);

        Product updated = existing.toBuilder()
                .name(request.getName() != null ? request.getName() : existing.getName())
                .description(request.getDescription() != null ? request.getDescription() : existing.getDescription())
                .price(request.getPrice() != null ? request.getPrice() : existing.getPrice())
                .stockQuantity(request.getStockQuantity() != null ? request.getStockQuantity() : existing.getStockQuantity())
                .category(request.getCategory() != null ? request.getCategory() : existing.getCategory())
                .tags(request.getTags() != null ? request.getTags() : existing.getTags())
                .active(request.getActive() != null ? request.getActive() : existing.isActive())
                .updatedBy(updatedBy)
                .build();

        Product saved = productRepository.save(updated);

        auditLogPort.log("Product", id.toString(), "UPDATE",
                existing, saved, updatedBy, null, null);

        return saved;
    }

    @Override
    @Transactional
    public Product patchProduct(UUID id, UpdateProductRequest request, UUID updatedBy) {
        return updateProduct(id, request, updatedBy);
    }

    @Override
    @Transactional
    @CacheEvict(value = "products", allEntries = true)
    public void deleteProduct(UUID id) {
        if (!productRepository.existsById(id)) {
            throw new ResourceNotFoundException("Product", id);
        }
        productRepository.deleteById(id);
        log.info("Product deleted: {}", id);
    }

    @Override
    @Transactional
    @CacheEvict(value = "products", allEntries = true)
    public List<Product> bulkCreateProducts(List<CreateProductRequest> requests, UUID createdBy) {
        log.info("Bulk creating {} products", requests.size());

        List<Product> products = requests.stream().map(req -> Product.builder()
                .sku(req.getSku())
                .name(req.getName())
                .description(req.getDescription())
                .price(req.getPrice())
                .stockQuantity(req.getStockQuantity())
                .category(req.getCategory())
                .tags(req.getTags())
                .active(true)
                .createdBy(createdBy)
                .updatedBy(createdBy)
                .build()).toList();

        return productRepository.saveAll(products);
    }

    @Override
    @Transactional
    @CacheEvict(value = "products", allEntries = true)
    public void bulkDeleteProducts(List<UUID> ids) {
        log.info("Bulk deleting {} products", ids.size());
        productRepository.deleteAllByIds(ids);
    }
}
