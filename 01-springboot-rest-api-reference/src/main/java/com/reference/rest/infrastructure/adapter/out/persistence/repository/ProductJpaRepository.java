package com.reference.rest.infrastructure.adapter.out.persistence.repository;

import com.reference.rest.infrastructure.adapter.out.persistence.entity.ProductEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ProductJpaRepository extends
        JpaRepository<ProductEntity, UUID>,
        JpaSpecificationExecutor<ProductEntity> {

    Optional<ProductEntity> findBySku(String sku);

    boolean existsBySku(String sku);

    Page<ProductEntity> findByCategory(String category, Pageable pageable);

    Page<ProductEntity> findByActive(boolean active, Pageable pageable);

    /** CASTs give PostgreSQL a type for null parameters (it would otherwise assume bytea). */
    @Query("""
        SELECT p FROM ProductEntity p
        WHERE (:active IS NULL OR p.active = :active)
          AND (CAST(:category AS string) IS NULL OR LOWER(p.category) = LOWER(CAST(:category AS string)))
          AND (CAST(:search AS string) IS NULL
               OR LOWER(p.name) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%'))
               OR LOWER(p.description) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')))
          AND (:minPrice IS NULL OR p.price >= :minPrice)
          AND (:maxPrice IS NULL OR p.price <= :maxPrice)
          AND (:inStock IS NULL OR (:inStock = true AND p.stockQuantity > 0)
                                OR (:inStock = false AND p.stockQuantity = 0))
        """)
    Page<ProductEntity> findWithFilters(
            @Param("active") Boolean active,
            @Param("category") String category,
            @Param("search") String search,
            @Param("minPrice") java.math.BigDecimal minPrice,
            @Param("maxPrice") java.math.BigDecimal maxPrice,
            @Param("inStock") Boolean inStock,
            Pageable pageable);

    @Query(value = """
        SELECT * FROM products
        WHERE (name ILIKE '%' || :query || '%'
            OR description ILIKE '%' || :query || '%')
          AND is_active = true
        ORDER BY similarity(name, :query) DESC
        LIMIT :limit
        """, nativeQuery = true)
    List<ProductEntity> searchByNameOrDescription(
            @Param("query") String query,
            @Param("limit") int limit);
}
