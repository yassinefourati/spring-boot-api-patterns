package com.reference.kafka.application;

import com.reference.kafka.domain.Order;
import com.reference.kafka.domain.OrderRepository;
import com.reference.kafka.messaging.EventCodec;
import com.reference.kafka.messaging.EventEnvelope;
import com.reference.kafka.messaging.Events;
import com.reference.kafka.messaging.Topics;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

/** Producer-side use cases: each writes business data and its event(s) in one transaction. */
@Service
public class OrderService {

    public record Placed(Order order, UUID eventId) {}

    private final OrderRepository orders;
    private final OutboxService outbox;

    public OrderService(OrderRepository orders, OutboxService outbox) {
        this.orders = orders;
        this.outbox = outbox;
    }

    @Transactional
    public Placed place(String customerId, String currency, List<Events.OrderLine> lines) {
        if (lines == null || lines.isEmpty()) throw new IllegalArgumentException("An order needs at least one line");
        long total = 0;
        for (Events.OrderLine l : lines) {
            if (l.quantity() <= 0 || l.unitPriceCents() < 0) throw new IllegalArgumentException("Invalid line for " + l.sku());
            total = Math.addExact(total, Math.multiplyExact(l.unitPriceCents(), (long) l.quantity()));
        }
        Order order = orders.save(new Order(customerId, total, currency.toUpperCase()));
        EventEnvelope e = outbox.enqueue(Topics.ORDER_CREATED, EventCodec.CURRENT.get(Topics.ORDER_CREATED),
            "Order", order.getId().toString(),
            new Events.OrderCreated(order.getId(), customerId, total, order.getCurrency(), lines));
        return new Placed(order, e.eventId());
    }

    /** Payment events use the ORDER id as key, so they land on the same partition as order.created and stay ordered. */
    @Transactional
    public UUID pay(UUID orderId, long amountCents, String method) {
        Order order = get(orderId);
        if (order.getStatus() == Order.Status.REJECTED) throw new IllegalStateException("Order " + orderId + " was rejected");
        if (order.getStatus() == Order.Status.PAID) throw new IllegalStateException("Order " + orderId + " is already paid");
        if (amountCents != order.getTotalCents())
            throw new IllegalArgumentException("Amount " + amountCents + " does not match order total " + order.getTotalCents());
        return outbox.enqueue(Topics.PAYMENT_COMPLETED, EventCodec.CURRENT.get(Topics.PAYMENT_COMPLETED),
            "Order", orderId.toString(),
            new Events.PaymentCompleted(UUID.randomUUID(), orderId, amountCents, order.getCurrency(), method)).eventId();
    }

    @Transactional(readOnly = true)
    public Order get(UUID id) {
        return orders.findById(id).orElseThrow(() -> new NoSuchElementException("Order not found: " + id));
    }
}
