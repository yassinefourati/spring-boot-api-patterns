package com.reference.rest.infrastructure.adapter.out.persistence;

import com.reference.rest.application.port.out.ProductRepository;
import com.reference.rest.domain.model.Product;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.ProductFilterRequest;
import com.reference.rest.infrastructure.adapter.out.persistence.mapper.ProductPersistenceMapper;
import com.reference.rest.infrastructure.adapter.out.persistence.repository.ProductJpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
public class ProductRepositoryAdapter implements ProductRepository {

    private final ProductJpaRepository jpaRepo;
    private final ProductPersistenceMapper mapper;

    public ProductRepositoryAdapter(ProductJpaRepository jpaRepo, ProductPersistenceMapper mapper) {
        this.jpaRepo = jpaRepo;
        this.mapper  = mapper;
    }

    @Override
    public Product save(Product p) { return mapper.toDomain(jpaRepo.saveAndFlush(mapper.toEntity(p))); }

    @Override
    public List<Product> saveAll(List<Product> products) {
        return jpaRepo.saveAllAndFlush(products.stream().map(mapper::toEntity).toList())
            .stream().map(mapper::toDomain).toList();
    }

    @Override
    public Optional<Product> findById(UUID id) { return jpaRepo.findById(id).map(mapper::toDomain); }

    @Override
    public Optional<Product> findBySku(String sku) { return jpaRepo.findBySku(sku).map(mapper::toDomain); }

    @Override
    public Page<Product> findAll(ProductFilterRequest f, Pageable pageable) {
        return jpaRepo.findWithFilters(f.getActive(), f.getCategory(), blankToNull(f.getSearch()),
            f.getMinPrice(), f.getMaxPrice(), f.getInStock(), pageable)
            .map(mapper::toDomain);
    }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    @Override
    public List<Product> search(String query, int limit) {
        return jpaRepo.searchByNameOrDescription(query, limit).stream().map(mapper::toDomain).toList();
    }

    @Override
    public boolean existsBySku(String sku) { return jpaRepo.existsBySku(sku); }

    @Override
    public boolean existsById(UUID id) { return jpaRepo.existsById(id); }

    @Override
    public void deleteById(UUID id) { jpaRepo.deleteById(id); }

    @Override
    public void deleteAllByIds(List<UUID> ids) { jpaRepo.deleteAllById(ids); }
}
