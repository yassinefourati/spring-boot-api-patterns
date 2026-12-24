package com.reference.fileapi.infrastructure.health;

import com.reference.fileapi.storage.FileStoragePort;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

@Component("storage")
public class StorageHealthIndicator implements HealthIndicator {

    private final FileStoragePort storage;

    public StorageHealthIndicator(FileStoragePort storage) { this.storage = storage; }

    @Override
    public Health health() {
        long start = System.nanoTime();
        try {
            storage.ping();
            return Health.up().withDetail("provider", storage.provider())
                .withDetail("latencyMs", (System.nanoTime() - start) / 1_000_000).build();
        } catch (RuntimeException e) {
            return Health.down().withDetail("provider", storage.provider()).withDetail("error", e.getMessage()).build();
        }
    }
}
