package com.reference.rabbitmq.messaging;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.ErrorResponseException;

import java.time.Duration;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Reliable publishing: every message is persistent, has a messageId (consumers de-duplicate on it),
 * and we wait for the broker's publisher confirm. With mandatory=true an unroutable message is
 * returned to us, so the caller learns that no queue received it instead of it being silently dropped.
 */
@Component
public class Publisher {

    public record Result(String messageId, String exchange, String routingKey, boolean routed) {}

    private final RabbitTemplate template;
    private final Duration confirmTimeout;

    public Publisher(RabbitTemplate template, @Value("${app.rabbit.confirm-timeout:PT5S}") Duration confirmTimeout) {
        this.template = template;
        this.confirmTimeout = confirmTimeout;
    }

    public Result publish(String exchange, String routingKey, Object payload, Map<String, Object> headers) {
        String messageId = UUID.randomUUID().toString();
        CorrelationData cd = new CorrelationData(messageId);
        template.convertAndSend(exchange, routingKey, payload, m -> {
            MessageProperties p = m.getMessageProperties();
            p.setMessageId(messageId);
            p.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
            p.setTimestamp(new Date());
            p.setAppId("rabbitmq-reference");
            if (headers != null) headers.forEach(p::setHeader);
            return m;
        }, cd);
        return await(cd, messageId, exchange, routingKey);
    }

    /** Publishes an already-serialized message (used for parking and replay). Keeps the given messageId. */
    public Result publishRaw(String exchange, String routingKey, byte[] body, String contentType, String messageId,
                             Map<String, Object> headers) {
        MessageProperties p = new MessageProperties();
        p.setContentType(contentType == null ? MessageProperties.CONTENT_TYPE_JSON : contentType);
        p.setMessageId(messageId == null ? UUID.randomUUID().toString() : messageId);
        p.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        p.setTimestamp(new Date());
        if (headers != null) headers.forEach(p::setHeader);
        CorrelationData cd = new CorrelationData(UUID.randomUUID().toString());
        template.send(exchange, routingKey, new Message(body, p), cd);
        return await(cd, p.getMessageId(), exchange, routingKey);
    }

    private Result await(CorrelationData cd, String messageId, String exchange, String routingKey) {
        try {
            CorrelationData.Confirm confirm = cd.getFuture().get(confirmTimeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!confirm.isAck()) throw unavailable("Broker rejected the message: " + confirm.getReason());
            return new Result(messageId, exchange, routingKey, cd.getReturned() == null);
        } catch (TimeoutException e) {
            throw unavailable("No publisher confirm from RabbitMQ within " + confirmTimeout.toSeconds() + "s");
        } catch (ExecutionException e) {
            throw unavailable("Publish failed: " + e.getCause().getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable("Interrupted while waiting for publisher confirm");
        }
    }

    private static ErrorResponseException unavailable(String detail) {
        return new ErrorResponseException(HttpStatus.SERVICE_UNAVAILABLE,
            ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, detail), null);
    }
}
