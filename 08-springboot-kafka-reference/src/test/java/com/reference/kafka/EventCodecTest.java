package com.reference.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.reference.kafka.messaging.EventCodec;
import com.reference.kafka.messaging.EventEnvelope;
import com.reference.kafka.messaging.Events;
import com.reference.kafka.messaging.InvalidEventException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EventCodecTest {

    private final EventCodec codec = new EventCodec(new ObjectMapper().registerModule(new JavaTimeModule()));

    @Test
    void v1_user_created_is_upcast_to_v2() {
        UUID id = UUID.randomUUID();
        String v1 = codec.encode(codec.wrap("user.created", 1, "User", id.toString(),
            new Events.UserCreatedV1(id, "ada@example.com", "Ada King Lovelace")));
        EventEnvelope decoded = codec.decode(v1);
        assertThat(decoded.version()).isEqualTo(2);
        Events.UserCreatedV2 user = codec.data(decoded, Events.UserCreatedV2.class);
        assertThat(user.firstName()).isEqualTo("Ada");
        assertThat(user.lastName()).isEqualTo("King Lovelace");
    }

    @Test
    void round_trip_keeps_event_id() {
        EventEnvelope e = codec.wrap("order.created", 1, "Order", "o1", java.util.Map.of("orderId", "o1"));
        assertThat(codec.decode(codec.encode(e)).eventId()).isEqualTo(e.eventId());
    }

    @Test
    void rejects_garbage_unknown_types_and_future_versions() {
        assertThatThrownBy(() -> codec.decode("not json")).isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> codec.decode(codec.encode(codec.wrap("nope.created", 1, "X", "1", java.util.Map.of("a", 1)))))
            .isInstanceOf(InvalidEventException.class).hasMessageContaining("Unknown event type");
        assertThatThrownBy(() -> codec.decode(codec.encode(codec.wrap("order.created", 9, "Order", "1", java.util.Map.of("a", 1)))))
            .isInstanceOf(InvalidEventException.class).hasMessageContaining("Unsupported version");
    }
}
