package com.reference.rabbitmq.application;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.StringNode;
import com.rabbitmq.client.Channel;
import com.reference.rabbitmq.domain.*;
import com.reference.rabbitmq.messaging.PermanentFailure;
import com.reference.rabbitmq.messaging.Publisher;
import com.reference.rabbitmq.messaging.Topology;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;

/**
 * The manual-ack consume loop shared by every listener:
 *
 *   duplicate messageId            → ack, log DUPLICATE (work not repeated)
 *   success                        → DB transaction commits, THEN ack
 *   PermanentFailure / bad JSON    → copy to the parking lot, then ack
 *   other exception, retry allowed → basicReject(requeue=false) → queue's DLX → retry queue (TTL) → back here
 *   other exception, no retries left (or queue without retry loop) → park, then ack
 *
 * The attempt number comes from the broker's x-death header, so it survives restarts.
 */
@Component
public class ConsumerSupport {

    private static final Logger log = LoggerFactory.getLogger(ConsumerSupport.class);

    private static final ObjectMapper JSON = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

    private final TransactionTemplate tx;
    private final ProcessedMessageRepository processed;
    private final MessageLogRepository messageLog;
    private final Publisher publisher;
    private final MeterRegistry meters;
    private final int maxAttempts;

    public ConsumerSupport(TransactionTemplate tx, ProcessedMessageRepository processed, MessageLogRepository messageLog,
                           Publisher publisher, MeterRegistry meters, @Value("${app.rabbit.retry.max-attempts:4}") int maxAttempts) {
        this.tx = tx;
        this.processed = processed;
        this.messageLog = messageLog;
        this.publisher = publisher;
        this.meters = meters;
        // Start at 0, otherwise increase() in the alert rule misses the first one after a restart
        for (String queue : Topology.CONSUMED_QUEUES) meters.counter("rabbit.consumer.messages", "queue", queue, "outcome", "parked");
        this.maxAttempts = maxAttempts;
    }

    public void consume(String queue, boolean retryable, Message message, Channel channel, Consumer<String> work) throws IOException {
        MessageProperties p = message.getMessageProperties();
        long tag = p.getDeliveryTag();
        String body = new String(message.getBody(), StandardCharsets.UTF_8);
        String messageId = p.getMessageId() != null ? p.getMessageId()
            : UUID.nameUUIDFromBytes(message.getBody()).toString();   // stable fallback for foreign producers
        int attempt = attempt(message, queue);

        try {
            tx.executeWithoutResult(s -> {
                if (processed.claim(queue, messageId) == 0) {
                    messageLog.save(entry(p, queue, messageId, body, MessageLog.Status.DUPLICATE, attempt, null));
                    return;
                }
                work.accept(body);
                messageLog.save(entry(p, queue, messageId, body, MessageLog.Status.PROCESSED, attempt, null));
            });
            channel.basicAck(tag, false);
            count(queue, "processed");
        } catch (PermanentFailure e) {
            parkThenAck(message, channel, queue, messageId, body, attempt, "Permanent: " + e.getMessage());
        } catch (RuntimeException e) {
            String reason = e.getClass().getSimpleName() + ": " + e.getMessage();
            if (retryable && attempt < maxAttempts) {
                log.warn("{} attempt {}/{} failed for {} — retrying later: {}", queue, attempt, maxAttempts, messageId, reason);
                safeLog(p, queue, messageId, body, MessageLog.Status.RETRYING, attempt, reason);
                channel.basicReject(tag, false);   // → DLX → retry queue → back after TTL
                count(queue, "retry");
            } else {
                parkThenAck(message, channel, queue, messageId, body, attempt, (retryable ? "Retries exhausted: " : "") + reason);
            }
        }
    }

    /** Ack only once the parked copy is confirmed by the broker; otherwise requeue so nothing is lost. */
    private void parkThenAck(Message message, Channel channel, String queue, String messageId, String body,
                             int attempt, String reason) throws IOException {
        long tag = message.getMessageProperties().getDeliveryTag();
        try {
            park(message, queue, messageId, body, attempt, reason);
            channel.basicAck(tag, false);
        } catch (RuntimeException e) {
            log.error("Could not park {} from {} — requeueing: {}", messageId, queue, e.getMessage());
            channel.basicNack(tag, false, true);
        }
    }

    private void park(Message message, String queue, String messageId, String body, int attempt, String reason) {
        MessageProperties p = message.getMessageProperties();
        Map<String, Object> headers = new HashMap<>();
        headers.put(Topology.H_ORIGINAL_EXCHANGE, Objects.toString(p.getReceivedExchange(), ""));
        headers.put(Topology.H_ORIGINAL_ROUTING_KEY, Objects.toString(p.getReceivedRoutingKey(), ""));
        headers.put(Topology.H_ORIGINAL_QUEUE, queue);
        headers.put(Topology.H_PARK_REASON, reason.length() > 1000 ? reason.substring(0, 1000) : reason);
        headers.put(Topology.H_ATTEMPTS, attempt);
        p.getHeaders().forEach((k, v) -> { if (!k.startsWith("x-")) headers.putIfAbsent(k, v); });
        publisher.publishRaw(Topology.PARKING_EXCHANGE, "", message.getBody(), p.getContentType(), messageId, headers);
        safeLog(p, queue, messageId, body, MessageLog.Status.PARKED, attempt, reason);
        count(queue, "parked");
        log.warn("Parked {} from {} after {} attempt(s): {}", messageId, queue, attempt, reason);
    }

    /** 1 + number of times this message was rejected from this queue (x-death is maintained by the broker). */
    static int attempt(Message message, String queue) {
        List<Map<String, ?>> deaths = message.getMessageProperties().getXDeathHeader();
        if (deaths == null) return 1;
        for (Map<String, ?> d : deaths) {
            if (queue.equals(d.get("queue")) && "rejected".equals(String.valueOf(d.get("reason")))) {
                Object c = d.get("count");
                return 1 + (c instanceof Number n ? n.intValue() : 0);
            }
        }
        return 1;
    }

    private void safeLog(MessageProperties p, String queue, String id, String body, MessageLog.Status s, int attempt, String error) {
        try {
            tx.executeWithoutResult(t -> messageLog.save(entry(p, queue, id, body, s, attempt, error)));
        } catch (RuntimeException e) {
            log.warn("Could not write message log: {}", e.getMessage());
        }
    }

    private static MessageLog entry(MessageProperties p, String queue, String id, String body, MessageLog.Status s, int attempt, String error) {
        String json = asJson(body);
        Object type = p.getHeaders().get("__TypeId__");
        return new MessageLog(p.getReceivedExchange(), p.getReceivedRoutingKey(), queue, id,
            type == null ? null : type.toString().replaceAll(".*[.$]", ""), json, s, attempt, error);
    }

    /** message_log.payload is JSONB: anything that is not valid JSON is stored as a JSON string. */
    private static String asJson(String body) {
        try {
            if (!JSON.readTree(body).isMissingNode()) return body;
        } catch (JacksonException e) {
            // not JSON: quoted below
        }
        return StringNode.valueOf(body).toString();
    }

    private void count(String queue, String outcome) {
        meters.counter("rabbit.consumer.messages", "queue", queue, "outcome", outcome).increment();
    }
}
