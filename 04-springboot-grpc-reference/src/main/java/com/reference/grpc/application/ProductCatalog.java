package com.reference.grpc.application;

import com.reference.grpc.domain.DomainExceptions.*;
import com.reference.grpc.domain.ProductEntity;
import com.reference.grpc.domain.ProductRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Transport-independent product use cases. Each public method is one transaction. */
@Service
@Transactional
public class ProductCatalog {

    public record NewProduct(String sku, String name, String description, long priceCents, int stock, String category) {}
    public record Changes(String name, String description, Long priceCents, Integer stock, String category) {}

    /** Proposals more than this far from the current price are rejected. */
    static final double MAX_PRICE_CHANGE = 0.20;

    private final ProductRepository products;

    public ProductCatalog(ProductRepository products) {
        this.products = products;
    }

    @Transactional(readOnly = true)
    public ProductEntity get(String id) {
        return products.findById(uuid(id)).orElseThrow(() -> new NotFound("Product", id));
    }

    @Transactional(readOnly = true)
    public Page<ProductEntity> page(String category, boolean inStockOnly, int page, int size) {
        return products.search(blankToNull(category), inStockOnly, PageRequest.of(page, size, Sort.by("name", "id")));
    }

    public ProductEntity create(NewProduct in) {
        if (in.sku() == null || !in.sku().matches("[A-Z0-9-]{3,100}")) throw new Invalid("sku must be 3-100 chars of A-Z, 0-9 or '-'");
        if (in.name() == null || in.name().isBlank() || in.name().length() > 255) throw new Invalid("name is required (max 255 chars)");
        if (in.priceCents() < 0) throw new Invalid("price_cents must be >= 0");
        if (in.stock() < 0) throw new Invalid("stock must be >= 0");
        if (products.existsBySku(in.sku())) throw new Duplicate("SKU already exists: " + in.sku());
        ProductEntity p = new ProductEntity();
        p.setSku(in.sku());
        p.setName(in.name().trim());
        p.setDescription(blankToNull(in.description()));
        p.priceCents(in.priceCents());
        p.setStock(in.stock());
        p.setCategory(blankToNull(in.category()));
        return products.save(p);
    }

    public ProductEntity update(String id, Changes in) {
        ProductEntity p = get(id);
        if (in.name() != null) {
            if (in.name().isBlank()) throw new Invalid("name must not be blank");
            p.setName(in.name().trim());
        }
        if (in.description() != null) p.setDescription(blankToNull(in.description()));
        if (in.priceCents() != null) {
            if (in.priceCents() < 0) throw new Invalid("price_cents must be >= 0");
            p.priceCents(in.priceCents());
        }
        if (in.stock() != null) {
            if (in.stock() < 0) throw new Invalid("stock must be >= 0");
            p.setStock(in.stock());
        }
        if (in.category() != null) p.setCategory(blankToNull(in.category()));
        return p;
    }

    public void delete(String id) {
        products.delete(get(id));
    }

    /** Applies the proposal when it is within ±20% of the current price; returns whether it was accepted. */
    public boolean proposePrice(String id, long proposedCents) {
        if (proposedCents <= 0) throw new Invalid("proposed price must be > 0");
        ProductEntity p = get(id);
        long current = p.priceCents();
        double change = current == 0 ? 1.0 : Math.abs(proposedCents - current) / (double) current;
        if (change > MAX_PRICE_CHANGE) return false;
        p.priceCents(proposedCents);
        return true;
    }

    private static UUID uuid(String id) {
        try { return UUID.fromString(id); }
        catch (IllegalArgumentException | NullPointerException e) { throw new Invalid("id must be a UUID"); }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
