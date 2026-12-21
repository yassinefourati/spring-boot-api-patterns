package com.reference.webhook.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Map;

@ConfigurationProperties(prefix = "app.webhooks")
public record WebhookProperties(Delivery delivery, boolean allowPrivateTargets, Incoming incoming) {

    public record Delivery(Duration connectTimeout, Duration readTimeout, int maxAttempts, Duration baseDelay,
                           Duration maxDelay, int batchSize, long pollIntervalMs, Duration lease,
                           int maxResponseBodyChars) {}

    public record Incoming(long maxPayloadBytes, Duration stripeTolerance, String githubSecret,
                           String stripeSecret, Map<String, String> sources) {
        public Incoming {
            sources = sources == null ? Map.of() : Map.copyOf(sources);
        }
    }
}
