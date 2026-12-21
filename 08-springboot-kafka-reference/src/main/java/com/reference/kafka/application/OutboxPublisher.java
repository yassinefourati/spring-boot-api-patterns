package com.reference.kafka.application;

import com.reference.kafka.domain.OutboxEvent;
import com.reference.kafka.domain.OutboxRepository;
import com.reference.kafka.messaging.Topics;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Relays outbox rows to Kafka.
 *  - Rows are locked with FOR UPDATE SKIP LOCKED, so several instances can run this concurrently.
 *  - Each send is synchronous (acks=all, idempotent producer) and the row is marked PUBLISHED in the
 *    same DB transaction that holds the lock. A crash after send but before commit re-sends the row
 *    → at-least-once; consumers de-duplicate on eventId.
 *  - On a send failure the batch stops, so later events of the same aggregate never overtake it.
 *  - After max-attempts the row becomes FAILED and needs an operator (POST /api/kafka/outbox/{id}/retry).
 */
@Component
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final OutboxRepository outbox;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate tx;
    private final MeterRegistry meters;
    private final int batchSize;
    private final Duration sendTimeout;
    private final int maxAttempts;
    private final Duration retention;
    private final ExecutorService kicker = Executors.newSingleThreadExecutor(r -> new Thread(r, "outbox-kick"));
    private final AtomicBoolean queued = new AtomicBoolean();

    public OutboxPublisher(OutboxRepository outbox, KafkaTemplate<String, String> kafka, TransactionTemplate tx,
                           MeterRegistry meters,
                           @Value("${app.kafka.outbox.batch-size:100}") int batchSize,
                           @Value("${app.kafka.outbox.send-timeout:PT10S}") Duration sendTimeout,
                           @Value("${app.kafka.outbox.max-attempts:10}") int maxAttempts,
                           @Value("${app.kafka.outbox.retention:P7D}") Duration retention) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.tx = tx;
        this.meters = meters;
        // Start at 0, otherwise increase() in the alert rule misses the first one after a restart
        for (String topic : Topics.ALL) meters.counter("outbox.send.failures", "topic", topic);
        this.batchSize = batchSize;
        this.sendTimeout = sendTimeout;
        this.maxAttempts = maxAttempts;
        this.retention = retention;
    }

    public void kick() {
        if (queued.compareAndSet(false, true)) kicker.submit(() -> { queued.set(false); publishPending(); });
    }

    @Scheduled(fixedDelayString = "${app.kafka.outbox.poll-interval-ms:1000}")
    public void publishPending() {
        try {
            Integer sent;
            do {
                sent = tx.execute(s -> publishBatch());
            } while (sent != null && sent == batchSize);
        } catch (Exception e) {
            log.error("Outbox relay failed", e);
        }
    }

    private int publishBatch() {
        List<OutboxEvent> batch = outbox.lockPending(batchSize);
        int sent = 0;
        for (OutboxEvent e : batch) {
            try {
                kafka.send(record(e)).get(sendTimeout.toMillis(), TimeUnit.MILLISECONDS);
                e.published();
                sent++;
                meters.counter("outbox.published", "topic", e.getTopic()).increment();
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            } catch (ExecutionException | TimeoutException ex) {
                Throwable cause = ex instanceof ExecutionException && ex.getCause() != null ? ex.getCause() : ex;
                e.failedAttempt(cause.getClass().getSimpleName() + ": " + cause.getMessage(), maxAttempts);
                meters.counter("outbox.send.failures", "topic", e.getTopic()).increment();
                log.warn("Outbox {} → {} failed (attempt {}): {}", e.getId(), e.getTopic(), e.getAttempts(), cause.getMessage());
                break;   // preserve ordering
            }
        }
        return sent;   // == batchSize only when a full batch went out → caller loops for more
    }

    private static ProducerRecord<String, String> record(OutboxEvent e) {
        ProducerRecord<String, String> r = new ProducerRecord<>(e.getTopic(), e.getMessageKey(), e.getPayload());
        r.headers().add("eventId", e.getId().toString().getBytes(StandardCharsets.UTF_8));
        r.headers().add("eventType", e.getEventType().getBytes(StandardCharsets.UTF_8));
        r.headers().add("eventVersion", Integer.toString(e.getEventVersion()).getBytes(StandardCharsets.UTF_8));
        r.headers().add("contentType", "application/json".getBytes(StandardCharsets.UTF_8));
        return r;
    }

    @Scheduled(cron = "0 30 3 * * *")
    @Transactional
    public void purgePublished() {
        int n = outbox.purgePublishedBefore(Instant.now().minus(retention));
        if (n > 0) log.info("Purged {} published outbox rows", n);
    }

    @PreDestroy
    void stop() { kicker.shutdownNow(); }
}
