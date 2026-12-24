package com.reference.sse.infrastructure.health;

import com.reference.sse.application.SseHub;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

@Component("sse")
public class SseHealthIndicator implements HealthIndicator {

    private final SseHub hub;

    public SseHealthIndicator(SseHub hub) { this.hub = hub; }

    @Override
    public Health health() {
        return Health.up().withDetails(hub.stats()).build();
    }
}
