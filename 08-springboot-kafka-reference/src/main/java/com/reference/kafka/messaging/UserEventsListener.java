package com.reference.kafka.messaging;

import com.reference.kafka.application.IdempotentConsumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** "Notifications" consumer group: sends the welcome e-mail. v1 and v2 events both arrive here as v2. */
@Component
public class UserEventsListener {

    static final String GROUP = "notifications";
    private static final Logger log = LoggerFactory.getLogger(UserEventsListener.class);

    private final IdempotentConsumer consumer;
    private final EventCodec codec;

    public UserEventsListener(IdempotentConsumer consumer, EventCodec codec) {
        this.consumer = consumer;
        this.codec = codec;
    }

    @KafkaListener(id = "notifications-users", topics = Topics.USER_CREATED, groupId = GROUP,
                   concurrency = "${app.kafka.partitions:3}")
    public void onUserCreated(ConsumerRecord<String, String> record) {
        consumer.handle(GROUP, record, event -> {
            Events.UserCreatedV2 user = codec.data(event, Events.UserCreatedV2.class);
            if (user.email() == null || !user.email().contains("@"))
                throw new InvalidEventException("user.created without a valid email");
            log.info("Welcome e-mail to {} <{}>", user.firstName(), user.email());
        });
    }
}
