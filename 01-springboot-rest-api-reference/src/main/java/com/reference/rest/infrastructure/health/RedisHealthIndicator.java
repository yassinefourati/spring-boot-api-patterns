package com.reference.rest.infrastructure.health;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

@Component("redis")
public class RedisHealthIndicator implements HealthIndicator {

    private final RedisConnectionFactory connectionFactory;

    public RedisHealthIndicator(RedisConnectionFactory connectionFactory) {
        this.connectionFactory = connectionFactory;
    }

    @Override
    public Health health() {
        try {
            Instant start = Instant.now();
            var conn = connectionFactory.getConnection();
            conn.ping();
            long latencyMs = Duration.between(start, Instant.now()).toMillis();
            conn.close();
            return Health.up()
                .withDetail("latencyMs", latencyMs)
                .withDetail("store", "Redis")
                .build();
        } catch (Exception e) {
            return Health.down().withDetail("error", e.getMessage()).build();
        }
    }
}
