package com.reference.kafka.messaging;

import com.reference.kafka.application.DeadLetterService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Captures everything that lands on any *.DLT topic into dead_letter_events for inspection and replay. */
@Component
public class DeadLetterListener {

    private final DeadLetterService service;

    public DeadLetterListener(DeadLetterService service) { this.service = service; }

    @KafkaListener(id = "dlt-recorder", topicPattern = ".*\\.DLT", groupId = "dlt-recorder",
                   containerFactory = "dltContainerFactory")
    public void onDeadLetter(ConsumerRecord<String, String> record) {
        service.record(record);
    }
}
