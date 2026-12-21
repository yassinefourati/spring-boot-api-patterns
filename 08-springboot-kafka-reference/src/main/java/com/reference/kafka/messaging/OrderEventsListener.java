package com.reference.kafka.messaging;

import com.reference.kafka.application.IdempotentConsumer;
import com.reference.kafka.domain.Order;
import com.reference.kafka.domain.OrderRepository;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * "Fulfilment" consumer group. Demonstrates the three outcomes of a consumer:
 *   - success           → order CONFIRMED (or REJECTED by a business rule — that is still a success);
 *   - transient failure → customerId starting with "flaky-" throws TransientProcessingException → retried → DLT;
 *   - permanent failure → customerId starting with "invalid-" throws InvalidEventException → DLT immediately.
 */
@Component
public class OrderEventsListener {

    static final String GROUP = "fulfilment";
    static final long MAX_AUTO_APPROVE_CENTS = 1_000_000_00L;
    private static final Logger log = LoggerFactory.getLogger(OrderEventsListener.class);

    private final IdempotentConsumer consumer;
    private final EventCodec codec;
    private final OrderRepository orders;

    public OrderEventsListener(IdempotentConsumer consumer, EventCodec codec, OrderRepository orders) {
        this.consumer = consumer;
        this.codec = codec;
        this.orders = orders;
    }

    @KafkaListener(id = "fulfilment-orders", topics = Topics.ORDER_CREATED, groupId = GROUP,
                   concurrency = "${app.kafka.partitions:3}")
    public void onOrderCreated(ConsumerRecord<String, String> record) {
        consumer.handle(GROUP, record, event -> {
            Events.OrderCreated data = codec.data(event, Events.OrderCreated.class);
            if (data.customerId().startsWith("invalid-"))
                throw new InvalidEventException("Customer " + data.customerId() + " is not allowed to order");
            if (data.customerId().startsWith("flaky-"))
                throw new TransientProcessingException("Inventory service unavailable");
            Order order = orders.findById(data.orderId())
                .orElseThrow(() -> new InvalidEventException("Order " + data.orderId() + " does not exist"));
            if (data.totalCents() > MAX_AUTO_APPROVE_CENTS) order.reject(); else order.confirm();
            log.info("Order {} → {}", order.getId(), order.getStatus());
        });
    }

    @KafkaListener(id = "fulfilment-payments", topics = Topics.PAYMENT_COMPLETED, groupId = GROUP,
                   concurrency = "${app.kafka.partitions:3}")
    public void onPaymentCompleted(ConsumerRecord<String, String> record) {
        consumer.handle(GROUP, record, event -> {
            Events.PaymentCompleted data = codec.data(event, Events.PaymentCompleted.class);
            Order order = orders.findById(data.orderId())
                .orElseThrow(() -> new InvalidEventException("Order " + data.orderId() + " does not exist"));
            try {
                order.markPaid();
            } catch (IllegalStateException e) {
                throw new InvalidEventException(e.getMessage(), e);
            }
            log.info("Order {} paid ({} {})", order.getId(), data.amountCents(), data.currency());
        });
    }
}
