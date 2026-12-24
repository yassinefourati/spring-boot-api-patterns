package com.reference.rabbitmq.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import com.reference.rabbitmq.application.ConsumerSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.io.IOException;

import static com.reference.rabbitmq.messaging.Topology.*;

/**
 * One listener per queue. All use manual acks through ConsumerSupport.
 * Test hooks on orders: customerId "invalid-…" → permanent failure (parked at once),
 * "flaky-…" → transient failure (retried via the TTL queue, then parked).
 */
@Component
public class Listeners {

    private static final Logger log = LoggerFactory.getLogger(Listeners.class);

    private final ConsumerSupport support;
    private final ObjectMapper json;

    public Listeners(ConsumerSupport support, ObjectMapper json) {
        this.support = support;
        this.json = json;
    }

    // ── Direct: orders (with delayed retries) ────────────────────────────

    @RabbitListener(id = "orders", queues = ORDERS_QUEUE, messageConverter = "rawConverter")
    public void orders(Message message, Channel channel) throws IOException {
        support.consume(ORDERS_QUEUE, true, message, channel, body -> {
            Messages.OrderPlaced o = parse(body, Messages.OrderPlaced.class);
            if (o.orderId() == null || o.customerId() == null) throw new PermanentFailure("orderId and customerId are required");
            if (o.amountCents() <= 0) throw new PermanentFailure("amountCents must be positive");
            if (o.customerId().startsWith("invalid-")) throw new PermanentFailure("Customer " + o.customerId() + " is blocked");
            if (o.customerId().startsWith("flaky-")) throw new IllegalStateException("Payment gateway timed out");
            log.info("Order {} for {} accepted ({} {})", o.orderId(), o.customerId(), o.amountCents(), o.currency());
        });
    }

    // ── Topic: notifications ─────────────────────────────────────────────

    @RabbitListener(id = "email", queues = EMAIL_QUEUE, messageConverter = "rawConverter")
    public void email(Message message, Channel channel) throws IOException {
        support.consume(EMAIL_QUEUE, false, message, channel, body -> deliver("email", parse(body, Messages.Notification.class)));
    }

    @RabbitListener(id = "sms", queues = SMS_QUEUE, messageConverter = "rawConverter")
    public void sms(Message message, Channel channel) throws IOException {
        support.consume(SMS_QUEUE, false, message, channel, body -> deliver("sms", parse(body, Messages.Notification.class)));
    }

    @RabbitListener(id = "critical", queues = CRITICAL_QUEUE, messageConverter = "rawConverter")
    public void critical(Message message, Channel channel) throws IOException {
        support.consume(CRITICAL_QUEUE, false, message, channel, body -> {
            Messages.Notification n = parse(body, Messages.Notification.class);
            log.warn("PAGING on-call: {} ({})", n.text(), n.channel());
        });
    }

    private void deliver(String channel, Messages.Notification n) {
        if (n.recipient() == null || n.recipient().isBlank()) throw new PermanentFailure("recipient is required");
        log.info("{} to {}: {}", channel, n.recipient(), n.text());
    }

    // ── Fanout: broadcast ────────────────────────────────────────────────

    @RabbitListener(id = "cache", queues = CACHE_QUEUE, messageConverter = "rawConverter")
    public void cache(Message message, Channel channel) throws IOException {
        support.consume(CACHE_QUEUE, false, message, channel, body ->
            log.info("cache service got broadcast {}", parse(body, Messages.Broadcast.class).type()));
    }

    @RabbitListener(id = "search", queues = SEARCH_QUEUE, messageConverter = "rawConverter")
    public void search(Message message, Channel channel) throws IOException {
        support.consume(SEARCH_QUEUE, false, message, channel, body ->
            log.info("search service got broadcast {}", parse(body, Messages.Broadcast.class).type()));
    }

    @RabbitListener(id = "instance", queues = "#{instanceBroadcastQueue.name}", messageConverter = "rawConverter")
    public void instance(Message message, Channel channel) throws IOException {
        support.consume("broadcast.instance", false, message, channel, body ->
            log.info("this instance evicts local caches for {}", parse(body, Messages.Broadcast.class).type()));
    }

    // ── Headers: reports ─────────────────────────────────────────────────

    @RabbitListener(id = "urgentPdf", queues = URGENT_PDF_QUEUE, messageConverter = "rawConverter")
    public void urgentPdf(Message message, Channel channel) throws IOException {
        support.consume(URGENT_PDF_QUEUE, false, message, channel, body ->
            log.info("rendering urgent PDF '{}'", parse(body, Messages.ReportRequest.class).title()));
    }

    @RabbitListener(id = "finance", queues = FINANCE_QUEUE, messageConverter = "rawConverter")
    public void finance(Message message, Channel channel) throws IOException {
        support.consume(FINANCE_QUEUE, false, message, channel, body ->
            log.info("finance report '{}'", parse(body, Messages.ReportRequest.class).title()));
    }

    private <T> T parse(String body, Class<T> type) {
        try {
            return json.readValue(body, type);
        } catch (JsonProcessingException e) {
            throw new PermanentFailure("Body is not a valid " + type.getSimpleName() + ": " + e.getOriginalMessage());
        }
    }
}
