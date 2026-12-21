package com.reference.graphql.application;

import com.reference.graphql.domain.Order;
import com.reference.graphql.domain.Product;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/**
 * Bridges committed domain changes to GraphQL subscriptions.
 * Events are emitted only after the transaction commits, so subscribers never see
 * an order that was rolled back. Single-instance only: for several replicas publish
 * through a broker (Redis pub/sub, Kafka) and feed each instance's sinks from it.
 */
@Component
public class DomainEvents {

    public record OrderCreated(Order order) {}
    public record OrderStatusChanged(Order order) {}
    public record ProductStockChanged(Product product) {}

    private final Sinks.Many<Order> orderCreated = Sinks.many().multicast().directBestEffort();
    private final Sinks.Many<Order> orderStatusChanged = Sinks.many().multicast().directBestEffort();
    private final Sinks.Many<Product> stockChanged = Sinks.many().multicast().directBestEffort();

    @TransactionalEventListener
    void on(OrderCreated e)         { orderCreated.tryEmitNext(e.order()); }
    @TransactionalEventListener
    void on(OrderStatusChanged e)   { orderStatusChanged.tryEmitNext(e.order()); }
    @TransactionalEventListener
    void on(ProductStockChanged e)  { stockChanged.tryEmitNext(e.product()); }

    public Flux<Order> orderCreated()        { return orderCreated.asFlux(); }
    public Flux<Order> orderStatusChanged()  { return orderStatusChanged.asFlux(); }
    public Flux<Product> productStockChanged() { return stockChanged.asFlux(); }
}
