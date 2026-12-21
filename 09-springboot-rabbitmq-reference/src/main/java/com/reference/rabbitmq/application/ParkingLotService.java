package com.reference.rabbitmq.application;

import com.reference.rabbitmq.domain.ParkedMessage;
import com.reference.rabbitmq.domain.ParkedMessageRepository;
import com.reference.rabbitmq.messaging.Publisher;
import com.reference.rabbitmq.messaging.Topology;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.*;

@Service
public class ParkingLotService {

    private final ParkedMessageRepository repository;
    private final Publisher publisher;

    public ParkingLotService(ParkedMessageRepository repository, Publisher publisher) {
        this.repository = repository;
        this.publisher = publisher;
    }

    /**
     * Two ways into the parking lot: the app parks explicitly (x-original-* headers), or the broker
     * dead-letters a message that was rejected/expired (x-death header). Both are normalised here.
     */
    @Transactional
    public void record(Message message) {
        MessageProperties p = message.getMessageProperties();
        Map<String, Object> h = p.getHeaders();
        String exchange = str(h.get(Topology.H_ORIGINAL_EXCHANGE));
        String routingKey = str(h.get(Topology.H_ORIGINAL_ROUTING_KEY));
        String queue = str(h.get(Topology.H_ORIGINAL_QUEUE));
        String reason = str(h.get(Topology.H_PARK_REASON));
        int attempts = h.get(Topology.H_ATTEMPTS) instanceof Number n ? n.intValue() : 1;

        List<Map<String, ?>> deaths = p.getXDeathHeader();
        if (exchange == null && deaths != null && !deaths.isEmpty()) {
            Map<String, ?> first = deaths.get(0);
            exchange = str(first.get("exchange"));
            Object keys = first.get("routing-keys");
            routingKey = keys instanceof List<?> l && !l.isEmpty() ? String.valueOf(l.get(0)) : "";
            queue = str(first.get("queue"));
            reason = "Dead-lettered by broker: " + first.get("reason");
            attempts = first.get("count") instanceof Number n ? n.intValue() : 1;
        }
        repository.save(new ParkedMessage(p.getMessageId(), exchange == null ? "" : exchange,
            routingKey == null ? "" : routingKey, queue, new String(message.getBody(), StandardCharsets.UTF_8),
            p.getContentType(), reason, attempts));
    }

    /** Publishes the original body again to its original exchange/routing key, keeping the messageId. */
    @Transactional
    public Map<String, Object> replay(UUID id) {
        ParkedMessage m = get(id);
        m.replayed();
        Publisher.Result r = publisher.publishRaw(m.getOriginalExchange(), m.getOriginalRoutingKey(),
            m.getPayload().getBytes(StandardCharsets.UTF_8), m.getContentType(), m.getMessageId(), Map.of("x-replayed-from", id.toString()));
        if (!r.routed()) throw new IllegalStateException("Replay was not routed to any queue (exchange '" + m.getOriginalExchange()
            + "', key '" + m.getOriginalRoutingKey() + "')");
        return view(m);
    }

    @Transactional
    public int replayAll() {
        List<ParkedMessage> all = repository.findByStatus(ParkedMessage.Status.NEW);
        all.forEach(m -> replay(m.getId()));
        return all.size();
    }

    @Transactional
    public Map<String, Object> discard(UUID id) {
        ParkedMessage m = get(id);
        m.discard();
        return view(m);
    }

    @Transactional(readOnly = true)
    public Page<Map<String, Object>> list(ParkedMessage.Status status, int page, int size) {
        PageRequest p = PageRequest.of(page, size);
        return (status == null ? repository.findAllByOrderByReceivedAtDesc(p) : repository.findByStatusOrderByReceivedAtDesc(status, p))
            .map(ParkingLotService::view);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> find(UUID id) {
        Map<String, Object> v = view(get(id));
        v.put("payload", get(id).getPayload());
        return v;
    }

    @Transactional(readOnly = true)
    public long countNew() { return repository.countByStatus(ParkedMessage.Status.NEW); }

    private ParkedMessage get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NoSuchElementException("Parked message not found: " + id));
    }

    private static String str(Object o) { return o == null ? null : o.toString(); }

    static Map<String, Object> view(ParkedMessage m) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", m.getId());
        v.put("messageId", m.getMessageId());
        v.put("originalExchange", m.getOriginalExchange());
        v.put("originalRoutingKey", m.getOriginalRoutingKey());
        v.put("originalQueue", m.getOriginalQueue());
        v.put("reason", m.getReason());
        v.put("attempts", m.getAttempts());
        v.put("status", m.getStatus());
        v.put("receivedAt", m.getReceivedAt());
        v.put("resolvedAt", m.getResolvedAt());
        return v;
    }
}
