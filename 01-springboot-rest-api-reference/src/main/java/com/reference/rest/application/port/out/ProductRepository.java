package com.reference.rest.application.port.out;

import com.reference.rest.domain.model.Product;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.ProductFilterRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Output port for Product persistence.
 * The domain/application layer defines this interface.
 * Infrastructure implements it.
 */
public interface ProductRepository {

    Product save(Product product);

    List<Product> saveAll(List<Product> products);

    Optional<Product> findById(UUID id);

    Optional<Product> findBySku(String sku);

    Page<Product> findAll(ProductFilterRequest filter, Pageable pageable);

    List<Product> search(String query, int limit);

    boolean existsBySku(String sku);

    boolean existsById(UUID id);

    void deleteById(UUID id);

    void deleteAllByIds(List<UUID> ids);
}
