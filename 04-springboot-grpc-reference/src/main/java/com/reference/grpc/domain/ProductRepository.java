package com.reference.grpc.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.UUID;

public interface ProductRepository extends JpaRepository<ProductEntity, UUID> {
    boolean existsBySku(String sku);

    @Query("SELECT p FROM ProductEntity p WHERE (:category IS NULL OR p.category = :category) AND (:inStockOnly = false OR p.stock > 0)")
    Page<ProductEntity> search(String category, boolean inStockOnly, Pageable pageable);
}
