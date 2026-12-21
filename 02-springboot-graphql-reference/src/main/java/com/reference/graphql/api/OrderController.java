package com.reference.graphql.api;

import com.reference.graphql.application.DomainEvents;
import com.reference.graphql.application.Inputs.CreateOrderInput;
import com.reference.graphql.application.OrderService;
import com.reference.graphql.application.PageResult;
import com.reference.graphql.domain.Order;
import com.reference.graphql.domain.OrderStatus;
import com.reference.graphql.domain.Product;
import jakarta.validation.Valid;
import org.springframework.data.domain.Sort;
import org.springframework.graphql.data.method.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.validation.annotation.Validated;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Controller
@Validated
public class OrderController {

    private final OrderService orders;
    private final DomainEvents events;

    public OrderController(OrderService orders, DomainEvents events) {
        this.orders = orders;
        this.events = events;
    }

    @QueryMapping
    @PreAuthorize("hasRole('USER')")
    public PageResult<Order> orders(@Argument Integer page, @Argument Integer size,
                                    @Argument OrderStatus status, @Argument UUID customerId) {
        return PageResult.of(orders.list(status, customerId, PageArgs.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"))));
    }

    @QueryMapping
    @PreAuthorize("hasRole('USER')")
    public Order order(@Argument UUID id) { return orders.get(id); }

    @MutationMapping
    @PreAuthorize("hasRole('USER')")
    public Order createOrder(@Argument @Valid CreateOrderInput input) { return orders.create(input); }

    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public Order updateOrderStatus(@Argument UUID id, @Argument OrderStatus status) { return orders.updateStatus(id, status); }

    @MutationMapping
    @PreAuthorize("hasRole('USER')")
    public Order cancelOrder(@Argument UUID id) { return orders.cancel(id); }

    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public boolean deleteOrder(@Argument UUID id) { return orders.delete(id); }

    // ── Subscriptions (graphql-ws protocol at /graphql-ws) ─────────────────────

    @SubscriptionMapping
    public Flux<Order> orderCreated() { return events.orderCreated(); }

    @SubscriptionMapping
    public Flux<Order> orderStatusChanged(@Argument UUID orderId) {
        return orderId == null ? events.orderStatusChanged()
                               : events.orderStatusChanged().filter(o -> o.getId().equals(orderId));
    }

    @SubscriptionMapping
    public Flux<Product> productStockChanged() { return events.productStockChanged(); }
}
