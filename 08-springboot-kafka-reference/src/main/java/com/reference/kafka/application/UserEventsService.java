package com.reference.kafka.application;

import com.reference.kafka.messaging.EventCodec;
import com.reference.kafka.messaging.Events;
import com.reference.kafka.messaging.Topics;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class UserEventsService {

    private final OutboxService outbox;

    public UserEventsService(OutboxService outbox) { this.outbox = outbox; }

    @Transactional
    public UUID userRegistered(String email, String firstName, String lastName) {
        UUID userId = UUID.randomUUID();
        return outbox.enqueue(Topics.USER_CREATED, EventCodec.CURRENT.get(Topics.USER_CREATED), "User", userId.toString(),
            new Events.UserCreatedV2(userId, email, firstName, lastName)).eventId();
    }

    /** Emits the OLD v1 schema, as a not-yet-upgraded producer would — consumers upcast it to v2. */
    @Transactional
    public UUID legacyUserRegistered(String email, String name) {
        UUID userId = UUID.randomUUID();
        return outbox.enqueue(Topics.USER_CREATED, 1, "User", userId.toString(),
            new Events.UserCreatedV1(userId, email, name)).eventId();
    }
}
