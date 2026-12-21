package com.reference.kafka.application;

import com.reference.kafka.domain.OutboxEvent;
import com.reference.kafka.domain.OutboxRepository;
import com.reference.kafka.messaging.EventCodec;
import com.reference.kafka.messaging.EventEnvelope;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Transactional outbox: instead of calling Kafka inside a business transaction (which can commit the
 * DB but lose the message, or send a message for a rolled-back change), the event is written to
 * outbox_events in the SAME transaction. OutboxPublisher sends it afterwards — at least once.
 * Consumers de-duplicate by eventId.
 */
@Service
public class OutboxService {

    private final OutboxRepository outbox;
    private final EventCodec codec;
    private final OutboxPublisher publisher;

    public OutboxService(OutboxRepository outbox, EventCodec codec, OutboxPublisher publisher) {
        this.outbox = outbox;
        this.codec = codec;
        this.publisher = publisher;
    }

    /** Must be called inside the business transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public EventEnvelope enqueue(String topic, int version, String aggregateType, String aggregateId, Object data) {
        EventEnvelope envelope = codec.wrap(topic, version, aggregateType, aggregateId, data);
        outbox.save(new OutboxEvent(envelope.eventId(), aggregateType, aggregateId, topic, version, codec.encode(envelope), topic));
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { publisher.kick(); }   // low latency; the poller is the safety net
        });
        return envelope;
    }
}
