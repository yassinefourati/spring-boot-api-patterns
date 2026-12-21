package com.reference.rabbitmq.application;

import com.reference.rabbitmq.messaging.Messages;
import com.reference.rabbitmq.messaging.Publisher;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Service;
import org.springframework.web.ErrorResponseException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

import static com.reference.rabbitmq.messaging.Topology.*;

/** One method per exchange type, plus RPC. */
@Service
public class MessagingService {

    private final Publisher publisher;
    private final RabbitTemplate template;

    public MessagingService(Publisher publisher, RabbitTemplate template) {
        this.publisher = publisher;
        this.template = template;
    }

    public Publisher.Result order(String customerId, long amountCents, String currency) {
        return publisher.publish(ORDERS_EXCHANGE, ORDER_CREATED,
            new Messages.OrderPlaced(UUID.randomUUID(), customerId, amountCents, currency), null);
    }

    /** Routing key notify.<channel>.<severity> — e.g. notify.email.info, notify.sms.critical. */
    public Publisher.Result notification(String channel, String severity, String recipient, String text) {
        return publisher.publish(NOTIFICATIONS_EXCHANGE, "notify." + channel + "." + severity,
            new Messages.Notification(channel, severity, recipient, text), null);
    }

    public Publisher.Result broadcast(String type, String text) {
        return publisher.publish(BROADCAST_EXCHANGE, "", new Messages.Broadcast(type, text), null);
    }

    /** Routed by headers, not by key. */
    public Publisher.Result report(String title, String format, String department, String priority) {
        Map<String, Object> headers = new LinkedHashMap<>();
        if (format != null) headers.put("format", format);
        if (department != null) headers.put("department", department);
        if (priority != null) headers.put("priority", priority);
        return publisher.publish(REPORTS_EXCHANGE, "", new Messages.ReportRequest(title, format, department, priority), headers);
    }

    /** Admin tool: publish arbitrary JSON anywhere (shows unroutable handling). */
    public Publisher.Result raw(String exchange, String routingKey, Map<String, Object> payload) {
        return publisher.publish(exchange, routingKey, payload, null);
    }

    /** Request/reply over RabbitMQ. 404 for unknown SKUs, 400 for bad input, 504 when nobody answers in time. */
    public Messages.PriceReply quote(String sku, int quantity) {
        Messages.PriceReply reply = template.convertSendAndReceiveAsType(RPC_EXCHANGE, PRICE_QUOTE,
            new Messages.PriceRequest(sku, quantity), new ParameterizedTypeReference<Messages.PriceReply>() {});
        if (reply == null) {
            throw new ErrorResponseException(HttpStatus.GATEWAY_TIMEOUT,
                ProblemDetail.forStatusAndDetail(HttpStatus.GATEWAY_TIMEOUT, "Price service did not reply in time"), null);
        }
        if (reply.error() != null) {
            if (reply.error().startsWith("Unknown SKU")) throw new NoSuchElementException(reply.error());
            throw new IllegalArgumentException(reply.error());
        }
        return reply;
    }
}
