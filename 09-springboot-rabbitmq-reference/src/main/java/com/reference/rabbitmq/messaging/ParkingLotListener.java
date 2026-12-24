package com.reference.rabbitmq.messaging;

import com.rabbitmq.client.Channel;
import com.reference.rabbitmq.application.ParkingLotService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.io.IOException;

/** Moves parked messages from the broker into parked_messages, where they can be inspected and replayed. */
@Component
public class ParkingLotListener {

    private static final Logger log = LoggerFactory.getLogger(ParkingLotListener.class);
    private final ParkingLotService service;

    public ParkingLotListener(ParkingLotService service) { this.service = service; }

    @RabbitListener(id = "parking", queues = Topology.PARKING_QUEUE, messageConverter = "rawConverter")
    public void onParked(Message message, Channel channel) throws IOException, InterruptedException {
        long tag = message.getMessageProperties().getDeliveryTag();
        try {
            service.record(message);
            channel.basicAck(tag, false);
        } catch (RuntimeException e) {
            log.error("Could not record parked message, will retry: {}", e.getMessage());
            Thread.sleep(1000);                 // simple back-off; the message stays on the broker
            channel.basicNack(tag, false, true);
        }
    }
}
