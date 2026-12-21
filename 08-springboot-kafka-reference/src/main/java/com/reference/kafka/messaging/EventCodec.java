package com.reference.kafka.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * JSON (de)serialization of envelopes plus schema evolution.
 *
 * Versioning rules used here:
 *  - additive, optional fields → same version (consumers ignore unknown fields);
 *  - renamed/removed/re-typed fields → new version + an upcaster from the previous one;
 *  - producers always write CURRENT; consumers accept anything ≤ CURRENT and upcast step by step.
 */
@Component
public class EventCodec {

    public static final Map<String, Integer> CURRENT = Map.of(
        Topics.USER_CREATED, 2,
        Topics.ORDER_CREATED, 1,
        Topics.PAYMENT_COMPLETED, 1);

    private final ObjectMapper json;

    public EventCodec(ObjectMapper json) { this.json = json; }

    public EventEnvelope wrap(String eventType, int version, String aggregateType, String aggregateId, Object data) {
        return new EventEnvelope(UUID.randomUUID(), eventType, version, Instant.now(), aggregateType, aggregateId,
            json.valueToTree(data));
    }

    public String encode(EventEnvelope envelope) {
        try {
            return json.writeValueAsString(envelope);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Event is not serializable", e);
        }
    }

    /** Parses and upcasts to the current version. @throws InvalidEventException for anything unusable. */
    public EventEnvelope decode(String value) {
        EventEnvelope e;
        try {
            e = json.readValue(value, EventEnvelope.class);
        } catch (JsonProcessingException ex) {
            throw new InvalidEventException("Message is not a valid event envelope: " + ex.getOriginalMessage(), ex);
        }
        if (e.eventId() == null || e.eventType() == null || e.data() == null || !e.data().isObject())
            throw new InvalidEventException("Envelope is missing eventId, eventType or data");
        Integer current = CURRENT.get(e.eventType());
        if (current == null) throw new InvalidEventException("Unknown event type: " + e.eventType());
        if (e.version() < 1 || e.version() > current)
            throw new InvalidEventException("Unsupported version " + e.version() + " of " + e.eventType() + " (max " + current + ")");
        return upcast(e, current);
    }

    public <T> T data(EventEnvelope e, Class<T> type) {
        try {
            return json.treeToValue(e.data(), type);
        } catch (JsonProcessingException ex) {
            throw new InvalidEventException("Payload does not match " + type.getSimpleName() + ": " + ex.getOriginalMessage(), ex);
        }
    }

    private EventEnvelope upcast(EventEnvelope e, int target) {
        EventEnvelope cur = e;
        while (cur.version() < target) {
            cur = switch (cur.eventType() + "@" + cur.version()) {
                case "user.created@1" -> userCreatedV1toV2(cur);
                default -> throw new InvalidEventException("No upcaster for " + cur.eventType() + " v" + cur.version());
            };
        }
        return cur;
    }

    /** v1 {name:"Ada Lovelace"} → v2 {firstName:"Ada", lastName:"Lovelace"} */
    private EventEnvelope userCreatedV1toV2(EventEnvelope e) {
        ObjectNode data = ((ObjectNode) e.data()).deepCopy();
        String name = data.path("name").asText("").trim();
        int space = name.indexOf(' ');
        data.put("firstName", space < 0 ? name : name.substring(0, space));
        data.put("lastName", space < 0 ? "" : name.substring(space + 1).trim());
        data.remove("name");
        return new EventEnvelope(e.eventId(), e.eventType(), 2, e.occurredAt(), e.aggregateType(), e.aggregateId(), data);
    }

    public JsonNode tree(String value) {
        try { return json.readTree(value); } catch (JsonProcessingException e) { return null; }
    }
}
