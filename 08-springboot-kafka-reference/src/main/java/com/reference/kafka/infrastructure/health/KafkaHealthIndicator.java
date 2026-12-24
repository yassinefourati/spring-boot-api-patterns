package com.reference.kafka.infrastructure.health;

import com.reference.kafka.domain.DeadLetterEventRepository;
import com.reference.kafka.domain.OutboxEvent;
import com.reference.kafka.domain.OutboxRepository;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** DOWN when no broker answers within 3s; reports outbox backlog and unresolved dead letters. */
@Component("kafkaPipeline")
public class KafkaHealthIndicator implements HealthIndicator {

    private final KafkaAdmin admin;
    private final OutboxRepository outbox;
    private final DeadLetterEventRepository deadLetters;

    public KafkaHealthIndicator(KafkaAdmin admin, OutboxRepository outbox, DeadLetterEventRepository deadLetters) {
        this.admin = admin;
        this.outbox = outbox;
        this.deadLetters = deadLetters;
    }

    @Override
    public Health health() {
        Map<String, Object> cfg = new HashMap<>(admin.getConfigurationProperties());
        cfg.put(AdminClientConfig.REQUEST_TIMEOUT_MS_CONFIG, 3000);
        cfg.put(AdminClientConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, 3000);
        long start = System.nanoTime();
        try (AdminClient client = AdminClient.create(cfg)) {
            int brokers = client.describeCluster().nodes().get(3, TimeUnit.SECONDS).size();
            return Health.up()
                .withDetail("brokers", brokers)
                .withDetail("latencyMs", (System.nanoTime() - start) / 1_000_000)
                .withDetail("outboxPending", outbox.countByStatus(OutboxEvent.Status.PENDING))
                .withDetail("outboxFailed", outbox.countByStatus(OutboxEvent.Status.FAILED))
                .withDetail("deadLettersNew", deadLetters.countByStatus(com.reference.kafka.domain.DeadLetterEvent.Status.NEW))
                .build();
        } catch (Exception e) {
            return Health.down().withDetail("error", e.getClass().getSimpleName() + ": " + e.getMessage()).build();
        }
    }
}
