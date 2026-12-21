package com.reference.soap.application;

import com.reference.soap.domain.*;
import com.reference.soap.persistence.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Use cases behind the three SOAP services. Transport-agnostic: no JAXB types here. */
@Service
@Transactional
public class CatalogService {

    public record NewCustomer(String firstName, String lastName, String email, String phone) {}
    public record CustomerChanges(String firstName, String lastName, String email, String phone) {}
    public record NewProduct(String name, String description, BigDecimal price, int stock) {}
    public record ProductChanges(String name, String description, BigDecimal price) {}
    public record Line(UUID productId, int quantity) {}

    private final CustomerRepository customers;
    private final ProductRepository products;
    private final OrderRepository orders;
    private final OrderLineRepository lines;

    public CatalogService(CustomerRepository customers, ProductRepository products, OrderRepository orders, OrderLineRepository lines) {
        this.customers = customers;
        this.products = products;
        this.orders = orders;
        this.lines = lines;
    }

    // ── Customers ────────────────────────────────────────────────────────────
    @Transactional(readOnly = true)
    public CustomerEntity customer(UUID id) { return customers.findById(id).orElseThrow(() -> new NotFoundException("Customer", id)); }

    @Transactional(readOnly = true)
    public Page<CustomerEntity> customers(Pageable p) { return customers.findAll(p); }

    public CustomerEntity createCustomer(NewCustomer in) {
        if (customers.existsByEmailIgnoreCase(in.email())) throw new BusinessRuleException("DUPLICATE_EMAIL", "Email already registered");
        CustomerEntity c = new CustomerEntity();
        c.setFirstName(in.firstName());
        c.setLastName(in.lastName());
        c.setEmail(in.email().toLowerCase());
        c.setPhone(in.phone());
        return customers.save(c);
    }

    public CustomerEntity updateCustomer(UUID id, CustomerChanges in) {
        CustomerEntity c = customer(id);
        if (in.firstName() != null) c.setFirstName(in.firstName());
        if (in.lastName() != null) c.setLastName(in.lastName());
        if (in.phone() != null) c.setPhone(in.phone());
        if (in.email() != null && !in.email().equalsIgnoreCase(c.getEmail())) {
            if (customers.existsByEmailIgnoreCase(in.email())) throw new BusinessRuleException("DUPLICATE_EMAIL", "Email already registered");
            c.setEmail(in.email().toLowerCase());
        }
        return c;
    }

    public void deleteCustomer(UUID id) {
        CustomerEntity c = customer(id);
        if (orders.existsByCustomerId(id)) throw new BusinessRuleException("HAS_ORDERS", "Customer has orders and cannot be deleted");
        customers.delete(c);
    }

    // ── Products ─────────────────────────────────────────────────────────────
    @Transactional(readOnly = true)
    public ProductEntity product(UUID id) { return products.findById(id).orElseThrow(() -> new NotFoundException("Product", id)); }

    @Transactional(readOnly = true)
    public Page<ProductEntity> products(boolean inStockOnly, Pageable p) {
        return inStockOnly ? products.findByStockGreaterThan(0, p) : products.findAll(p);
    }

    public ProductEntity createProduct(NewProduct in) {
        ProductEntity p = new ProductEntity();
        p.setName(in.name());
        p.setDescription(in.description());
        p.setPrice(in.price());
        p.setStock(in.stock());
        return products.save(p);
    }

    public ProductEntity updateProduct(UUID id, ProductChanges in) {
        ProductEntity p = product(id);
        if (in.name() != null) p.setName(in.name());
        if (in.description() != null) p.setDescription(in.description());
        if (in.price() != null) p.setPrice(in.price());
        return p;
    }

    public ProductEntity adjustStock(UUID id, int delta) {
        if (delta == 0) throw new BusinessRuleException("ZERO_DELTA", "delta must not be zero");
        ProductEntity p = product(id);
        p.changeStock(delta);
        return p;
    }

    public void deleteProduct(UUID id) {
        ProductEntity p = product(id);
        if (lines.existsByProductId(id)) throw new BusinessRuleException("IN_USE", "Product appears on orders and cannot be deleted");
        products.delete(p);
    }

    // ── Orders ───────────────────────────────────────────────────────────────
    @Transactional(readOnly = true)
    public OrderEntity order(UUID id) { return orders.findById(id).orElseThrow(() -> new NotFoundException("Order", id)); }

    @Transactional(readOnly = true)
    public Page<OrderEntity> orders(UUID customerId, OrderState status, Pageable p) { return orders.search(customerId, status, p); }

    public OrderEntity createOrder(UUID customerId, List<Line> requested) {
        customer(customerId);
        Map<UUID, Integer> qty = new LinkedHashMap<>();
        requested.forEach(l -> qty.merge(l.productId(), l.quantity(), Integer::sum));

        OrderEntity order = new OrderEntity();
        order.setCustomerId(customerId);
        qty.forEach((productId, quantity) -> {
            ProductEntity p = product(productId);
            p.changeStock(-quantity);       // reserve; optimistic lock guards concurrent orders
            order.addLine(p, quantity);
        });
        return orders.save(order);
    }

    public OrderEntity updateStatus(UUID id, OrderState target) {
        if (target == OrderState.CANCELLED) return cancel(id);
        OrderEntity o = order(id);
        o.moveTo(target);
        return o;
    }

    public OrderEntity cancel(UUID id) {
        OrderEntity o = order(id);
        o.moveTo(OrderState.CANCELLED);
        o.getLines().forEach(l -> product(l.getProductId()).changeStock(l.getQuantity()));
        return o;
    }
}
