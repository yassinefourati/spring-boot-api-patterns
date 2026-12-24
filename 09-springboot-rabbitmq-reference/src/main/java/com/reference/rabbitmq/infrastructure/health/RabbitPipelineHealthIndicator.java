package com.reference.rabbitmq.infrastructure.health;

import com.reference.rabbitmq.application.ParkingLotService;
import com.reference.rabbitmq.messaging.Topology;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.QueueInformation;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Complements Spring Boot's built-in "rabbit" health check (broker reachable) with pipeline facts:
 * backlog on the main queue and unresolved parked messages. Reports OUT_OF_SERVICE-worthy data
 * but stays UP — alert on the numbers in Prometheus rather than failing readiness.
 */
@Component("rabbitPipeline")
public class RabbitPipelineHealthIndicator implements HealthIndicator {

    private final AmqpAdmin admin;
    private final ParkingLotService parking;

    public RabbitPipelineHealthIndicator(AmqpAdmin admin, ParkingLotService parking) {
        this.admin = admin;
        this.parking = parking;
    }

    @Override
    public Health health() {
        try {
            QueueInformation orders = admin.getQueueInfo(Topology.ORDERS_QUEUE);
            QueueInformation retry = admin.getQueueInfo(Topology.ORDERS_RETRY_QUEUE);
            return Health.up()
                .withDetail("ordersReady", orders == null ? -1 : orders.getMessageCount())
                .withDetail("ordersConsumers", orders == null ? 0 : orders.getConsumerCount())
                .withDetail("ordersWaitingRetry", retry == null ? -1 : retry.getMessageCount())
                .withDetail("parkedUnresolved", parking.countNew())
                .build();
        } catch (Exception e) {
            return Health.down().withDetail("error", e.getMessage()).build();
        }
    }
}
