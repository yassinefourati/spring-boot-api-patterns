package com.reference.graphql.application;

import com.reference.graphql.application.Inputs.CreateProductInput;
import com.reference.graphql.application.Inputs.ProductFilter;
import com.reference.graphql.application.Inputs.UpdateProductInput;
import com.reference.graphql.domain.BusinessRuleException;
import com.reference.graphql.domain.NotFoundException;
import com.reference.graphql.domain.Product;
import com.reference.graphql.persistence.OrderItemRepository;
import com.reference.graphql.persistence.ProductRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Service
@Transactional
public class ProductService {

    private final ProductRepository products;
    private final OrderItemRepository items;
    private final ApplicationEventPublisher events;

    public ProductService(ProductRepository products, OrderItemRepository items, ApplicationEventPublisher events) {
        this.products = products;
        this.items = items;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public Page<Product> list(ProductFilter filter, Pageable pageable) {
        return products.findAll(spec(filter), pageable);
    }

    @Transactional(readOnly = true)
    public Product get(UUID id) { return products.findById(id).orElseThrow(() -> new NotFoundException("Product", id)); }

    @Transactional(readOnly = true)
    public List<Product> getAll(Collection<UUID> ids) { return products.findAllById(ids); }

    public Product create(CreateProductInput in) {
        Product p = new Product();
        p.setName(in.name());
        p.setDescription(in.description());
        p.setPrice(in.price());
        p.setStock(in.stock());
        p.setCategory(in.category());
        return products.save(p);
    }

    public Product update(UUID id, UpdateProductInput in) {
        Product p = get(id);
        if (in.name() != null) p.setName(in.name());
        if (in.description() != null) p.setDescription(in.description());
        if (in.price() != null) p.setPrice(in.price());
        if (in.category() != null) p.setCategory(in.category());
        if (in.stock() != null && in.stock() != p.getStock()) {
            p.setStock(in.stock());
            events.publishEvent(new DomainEvents.ProductStockChanged(p));
        }
        return p;
    }

    public boolean delete(UUID id) {
        Product p = get(id);
        if (items.existsByProductId(id)) {
            throw new BusinessRuleException("IN_USE", "Product appears on orders and cannot be deleted");
        }
        products.delete(p);
        return true;
    }

    private static Specification<Product> spec(ProductFilter f) {
        return (root, query, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            if (f != null) {
                if (f.category() != null) ps.add(cb.equal(cb.lower(root.get("category")), f.category().toLowerCase()));
                if (f.minPrice() != null) ps.add(cb.greaterThanOrEqualTo(root.get("price"), f.minPrice()));
                if (f.maxPrice() != null) ps.add(cb.lessThanOrEqualTo(root.get("price"), f.maxPrice()));
                if (Boolean.TRUE.equals(f.inStock())) ps.add(cb.greaterThan(root.get("stock"), 0));
                if (Boolean.FALSE.equals(f.inStock())) ps.add(cb.equal(root.get("stock"), 0));
                if (f.search() != null && !f.search().isBlank()) {
                    String like = "%" + f.search().toLowerCase() + "%";
                    ps.add(cb.or(cb.like(cb.lower(root.get("name")), like), cb.like(cb.lower(root.get("description")), like)));
                }
            }
            return cb.and(ps.toArray(Predicate[]::new));
        };
    }
}
