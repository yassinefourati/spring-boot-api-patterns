package com.reference.kafka.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.reference.kafka.domain.DeadLetterEvent;
import com.reference.kafka.domain.DeadLetterEventRepository;
import com.reference.kafka.messaging.EventCodec;
import com.reference.kafka.messaging.Topics;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;

@Service
public class DeadLetterService {

    private static final Logger log = LoggerFactory.getLogger(DeadLetterService.class);

    private final DeadLetterEventRepository repository;
    private final KafkaTemplate<String, String> kafka;
    private final EventCodec codec;
    private final MeterRegistry meters;

    public DeadLetterService(DeadLetterEventRepository repository, KafkaTemplate<String, String> kafka,
                             EventCodec codec, MeterRegistry meters) {
        this.repository = repository;
        this.kafka = kafka;
        this.codec = codec;
        this.meters = meters;
        // Start at 0, otherwise increase() in the alert rule misses the first one after a restart
        for (String topic : Topics.ALL) meters.counter("kafka.dlt.received", "topic", topic);
    }

    @Transactional
    public void record(ConsumerRecord<String, String> r) {
        if (repository.existsByDltTopicAndDltPartitionAndDltOffset(r.topic(), r.partition(), r.offset())) return;
        String original = header(r, KafkaHeaders.DLT_ORIGINAL_TOPIC);
        if (original == null) original = r.topic().endsWith(Topics.DLT_SUFFIX)
            ? r.topic().substring(0, r.topic().length() - Topics.DLT_SUFFIX.length()) : r.topic();
        String exClass = Optional.ofNullable(header(r, KafkaHeaders.DLT_EXCEPTION_CAUSE_FQCN))
            .orElse(header(r, KafkaHeaders.DLT_EXCEPTION_FQCN));
        String exMessage = header(r, KafkaHeaders.DLT_EXCEPTION_MESSAGE);
        String value = r.value() == null ? "" : r.value();
        JsonNode tree = codec.tree(value);
        String eventType = tree == null ? null : tree.path("eventType").asText(null);
        repository.save(new DeadLetterEvent(original, r.topic(), r.partition(), r.offset(), r.key(), value,
            eventType, exClass, exMessage));
        meters.counter("kafka.dlt.received", "topic", original).increment();
        log.warn("Dead letter from {} (key {}): {} — {}", original, r.key(), exClass, exMessage);
    }

    /** Re-publishes the original payload to the original topic. Fix the cause first, or it will come back. */
    @Transactional
    public Map<String, Object> replay(UUID id) {
        DeadLetterEvent d = get(id);
        d.replayed();
        send(d);
        return view(d);
    }

    @Transactional
    public int replayAll(String originalTopic) {
        List<DeadLetterEvent> all = originalTopic == null
            ? repository.findByStatus(DeadLetterEvent.Status.NEW)
            : repository.findByStatusAndOriginalTopic(DeadLetterEvent.Status.NEW, originalTopic);
        for (DeadLetterEvent d : all) { d.replayed(); send(d); }
        return all.size();
    }

    @Transactional
    public Map<String, Object> discard(UUID id) {
        DeadLetterEvent d = get(id);
        d.discard();
        return view(d);
    }

    @Transactional(readOnly = true)
    public Page<Map<String, Object>> list(DeadLetterEvent.Status status, int page, int size) {
        PageRequest p = PageRequest.of(page, size);
        return (status == null ? repository.findAllByOrderByReceivedAtDesc(p)
                               : repository.findByStatusOrderByReceivedAtDesc(status, p)).map(DeadLetterService::view);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> find(UUID id) {
        Map<String, Object> v = view(get(id));
        v.put("payload", get(id).getPayload());
        return v;
    }

    @Transactional(readOnly = true)
    public Map<String, Map<String, Long>> stats() {
        Map<String, Map<String, Long>> m = new TreeMap<>();
        repository.stats().forEach(row -> m.computeIfAbsent((String) row[0], k -> new TreeMap<>())
            .put(row[1].toString(), (Long) row[2]));
        return m;
    }

    private void send(DeadLetterEvent d) {
        ProducerRecord<String, String> rec = new ProducerRecord<>(d.getOriginalTopic(), d.getMessageKey(), d.getPayload());
        rec.headers().add("replayedFromDlt", d.getId().toString().getBytes(StandardCharsets.UTF_8));
        try {
            kafka.send(rec).get(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while replaying " + d.getId());
        } catch (Exception e) {
            throw new IllegalStateException("Kafka rejected the replay of " + d.getId() + ": " + e.getMessage());
        }
    }

    private DeadLetterEvent get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NoSuchElementException("Dead letter not found: " + id));
    }

    private static String header(ConsumerRecord<?, ?> r, String name) {
        Header h = r.headers().lastHeader(name);
        return h == null ? null : new String(h.value(), StandardCharsets.UTF_8);
    }

    static Map<String, Object> view(DeadLetterEvent d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.getId());
        m.put("originalTopic", d.getOriginalTopic());
        m.put("key", d.getMessageKey());
        m.put("eventType", d.getEventType());
        m.put("exceptionClass", d.getExceptionClass());
        m.put("exceptionMessage", d.getExceptionMessage());
        m.put("status", d.getStatus());
        m.put("replayCount", d.getReplayCount());
        m.put("receivedAt", d.getReceivedAt());
        m.put("resolvedAt", d.getResolvedAt());
        m.put("dltPosition", d.getDltTopic() + "-" + d.getDltPartition() + "@" + d.getDltOffset());
        return m;
    }
}
