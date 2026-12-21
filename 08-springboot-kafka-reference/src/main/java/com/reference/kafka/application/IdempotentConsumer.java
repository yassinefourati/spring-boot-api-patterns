package com.reference.kafka.application;

import com.reference.kafka.domain.EventLogEntry;
import com.reference.kafka.domain.EventLogRepository;
import com.reference.kafka.domain.ProcessedEvent;
import com.reference.kafka.domain.ProcessedEventRepository;
import com.reference.kafka.messaging.EventCodec;
import com.reference.kafka.messaging.EventEnvelope;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.function.Consumer;

/**
 * Exactly-once *effects* on top of at-least-once delivery: the side effect, the processed_events marker
 * and the audit log row commit in one DB transaction. A redelivered event finds its marker and is skipped.
 * If the transaction fails, nothing is recorded and the error handler retries / dead-letters the record.
 */
@Component
public class IdempotentConsumer {

    private static final Logger log = LoggerFactory.getLogger(IdempotentConsumer.class);

    private final EventCodec codec;
    private final ProcessedEventRepository processed;
    private final EventLogRepository eventLog;
    private final MeterRegistry meters;

    public IdempotentConsumer(EventCodec codec, ProcessedEventRepository processed, EventLogRepository eventLog,
                              MeterRegistry meters) {
        this.codec = codec;
        this.processed = processed;
        this.eventLog = eventLog;
        this.meters = meters;
    }

    @Transactional
    public void handle(String consumerGroup, ConsumerRecord<String, String> record, Consumer<EventEnvelope> action) {
        EventEnvelope event = codec.decode(record.value());
        if (processed.existsById(new ProcessedEvent.Key(consumerGroup, event.eventId()))) {
            log.info("Skipping duplicate {} {} for {}", event.eventType(), event.eventId(), consumerGroup);
            eventLog.save(entry(consumerGroup, record, event, "DUPLICATE"));
            meters.counter("kafka.consumer.events", "group", consumerGroup, "topic", record.topic(), "outcome", "duplicate").increment();
            return;
        }
        action.accept(event);
        processed.save(new ProcessedEvent(consumerGroup, event.eventId()));
        eventLog.save(entry(consumerGroup, record, event, "PROCESSED"));
        meters.counter("kafka.consumer.events", "group", consumerGroup, "topic", record.topic(), "outcome", "processed").increment();
    }

    private static EventLogEntry entry(String group, ConsumerRecord<String, String> r, EventEnvelope e, String status) {
        return new EventLogEntry(r.topic(), r.partition(), r.offset(), e.eventId(), r.key(), e.eventType(), e.version(),
            r.value(), group, status);
    }
}
