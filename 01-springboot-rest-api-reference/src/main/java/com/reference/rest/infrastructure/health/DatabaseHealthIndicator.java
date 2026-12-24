package com.reference.rest.infrastructure.health;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

@Component("database")
public class DatabaseHealthIndicator implements HealthIndicator {

    private final JdbcTemplate jdbc;

    public DatabaseHealthIndicator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Health health() {
        try {
            Instant start = Instant.now();
            Integer result = jdbc.queryForObject("SELECT 1", Integer.class);
            long latencyMs = Duration.between(start, Instant.now()).toMillis();

            if (result != null && result == 1) {
                return Health.up()
                    .withDetail("latencyMs", latencyMs)
                    .withDetail("database", "PostgreSQL")
                    .build();
            }
            return Health.down().withDetail("reason", "Unexpected query result").build();
        } catch (Exception e) {
            return Health.down()
                .withDetail("error", e.getMessage())
                .build();
        }
    }
}
