package com.reference.kafka.messaging;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

/**
 * Every message value is one of these, as JSON. The schema of {@code data} is identified by
 * (eventType, version); consumers upcast old versions before handling (see EventCodec).
 */
public record EventEnvelope(UUID eventId, String eventType, int version, Instant occurredAt,
                            String aggregateType, String aggregateId, JsonNode data) {}
