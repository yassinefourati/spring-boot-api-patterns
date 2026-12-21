package com.reference.webhook.application;

import com.reference.webhook.domain.*;
import com.reference.webhook.infrastructure.security.SsrfProtectionValidator;
import com.reference.webhook.infrastructure.security.WebhookSignatureVerifier;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Delivers PENDING rows. Safe to run on many instances at once:
 *  1. claim a batch with UPDATE … WHERE id IN (SELECT … FOR UPDATE SKIP LOCKED) — each row goes to one worker,
 *     with a lease; if a worker dies mid-delivery the lease expires and another worker retries it;
 *  2. POST each one outside any DB transaction (virtual threads, so slow endpoints don't block others);
 *  3. record the outcome: SUCCEEDED, PENDING with the next retry time, or DEAD (+ dead-letter row).
 *
 * Retry policy: 2xx = success; 5xx, 408, 429 and network errors are retried with exponential backoff
 * (base × 3^(attempt-1), capped, ±20% jitter, Retry-After honoured); other 4xx are permanent failures;
 * 410 Gone also deactivates the endpoint.
 */
@Component
public class DeliveryWorker {

    private static final Logger log = LoggerFactory.getLogger(DeliveryWorker.class);

    private static final String CLAIM_SQL = """
        UPDATE webhook_deliveries d
           SET status = 'IN_PROGRESS', locked_until = now() + (? * interval '1 millisecond')
         WHERE d.id IN (SELECT id FROM webhook_deliveries
                         WHERE (status = 'PENDING' AND next_retry_at <= now())
                            OR (status = 'IN_PROGRESS' AND locked_until < now())
                         ORDER BY next_retry_at NULLS FIRST
                         LIMIT ?
                         FOR UPDATE SKIP LOCKED)
        RETURNING d.id""";

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final WebhookDeliveryRepository deliveries;
    private final WebhookEndpointRepository endpoints;
    private final DeadLetterRepository deadLetters;
    private final WebhookSignatureVerifier signer;
    private final SsrfProtectionValidator ssrf;
    private final WebhookProperties.Delivery cfg;
    private final MeterRegistry meters;
    private final HttpClient http;
    private final ExecutorService kicker = Executors.newSingleThreadExecutor(r -> new Thread(r, "webhook-kick"));
    private final AtomicBoolean kickQueued = new AtomicBoolean();

    public DeliveryWorker(JdbcTemplate jdbc, TransactionTemplate tx, WebhookDeliveryRepository deliveries,
                          WebhookEndpointRepository endpoints, DeadLetterRepository deadLetters,
                          WebhookSignatureVerifier signer, SsrfProtectionValidator ssrf,
                          WebhookProperties props, MeterRegistry meters) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.deliveries = deliveries;
        this.endpoints = endpoints;
        this.deadLetters = deadLetters;
        this.signer = signer;
        this.ssrf = ssrf;
        this.cfg = props.delivery();
        this.meters = meters;
        for (String outcome : new String[]{"succeeded", "retry", "dead"}) timer(outcome);   // Start at 0, otherwise increase() in the alert rule misses the first one after a restart
        this.http = HttpClient.newBuilder()
            .connectTimeout(cfg.connectTimeout())
            .followRedirects(HttpClient.Redirect.NEVER)       // a redirect could point at a private address
            .build();
    }

    /** Ask for an immediate run (coalesced: at most one queued kick at a time). */
    public void kick() {
        if (kickQueued.compareAndSet(false, true)) {
            kicker.submit(() -> { kickQueued.set(false); poll(); });
        }
    }

    @Scheduled(fixedDelayString = "${app.webhooks.delivery.poll-interval-ms:2000}")
    public void poll() {
        try {
            List<UUID> claimed;
            do {
                claimed = tx.execute(s -> jdbc.queryForList(CLAIM_SQL, UUID.class, cfg.lease().toMillis(), cfg.batchSize()));
                if (claimed == null || claimed.isEmpty()) return;
                try (ExecutorService vt = Executors.newVirtualThreadPerTaskExecutor()) {
                    claimed.forEach(id -> vt.submit(() -> attempt(id)));
                }
            } while (claimed.size() == cfg.batchSize());
        } catch (Exception e) {
            log.error("Webhook delivery poll failed", e);
        }
    }

    void attempt(UUID deliveryId) {
        WebhookDelivery d = deliveries.findById(deliveryId).orElse(null);
        if (d == null) return;
        WebhookEndpoint endpoint = endpoints.findById(d.getEndpointId()).orElse(null);
        if (endpoint == null) return;   // endpoint deleted; its deliveries cascade away

        int attemptNo = d.getAttemptCount() + 1;
        if (!endpoint.isActive() && !"webhook.ping".equals(d.getEventType())) {
            finish(d, endpoint, null, null, "Endpoint is inactive", 0, false, null);
            return;
        }
        try {
            ssrf.validate(endpoint.getUrl());   // re-check: DNS may have changed since registration
        } catch (IllegalArgumentException e) {
            finish(d, endpoint, null, null, "Blocked: " + e.getMessage(), 0, false, null);
            return;
        }

        long ts = Instant.now().getEpochSecond();
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint.getUrl()))
            .timeout(cfg.readTimeout())
            .header("Content-Type", "application/json")
            .header("User-Agent", "webhook-reference/1.0")
            .header("X-Webhook-Id", d.getId().toString())
            .header("X-Webhook-Event-Id", d.getEventId().toString())
            .header("X-Webhook-Event", d.getEventType())
            .header("X-Webhook-Attempt", Integer.toString(attemptNo))
            .header("X-Webhook-Timestamp", Long.toString(ts))
            .header("X-Webhook-Signature", signer.signOutgoing(ts, d.getPayload(), endpoint.getSecret()))
            .POST(HttpRequest.BodyPublishers.ofString(d.getPayload()))
            .build();

        long start = System.nanoTime();
        try {
            HttpResponse<String> res = http.send(request, HttpResponse.BodyHandlers.ofString());
            long ms = (System.nanoTime() - start) / 1_000_000;
            int status = res.statusCode();
            String body = truncate(res.body());
            if (status >= 200 && status < 300) {
                tx.executeWithoutResult(s -> { d.recordSuccess(status, body, ms); deliveries.save(d); });
                record("succeeded", ms);
                return;
            }
            boolean retryable = status >= 500 || status == 408 || status == 429;
            Duration retryAfter = res.headers().firstValue("Retry-After").map(DeliveryWorker::parseRetryAfter).orElse(null);
            if (status == 410) {
                tx.executeWithoutResult(s -> { endpoint.deactivate(); endpoints.save(endpoint); });
                log.warn("Endpoint {} answered 410 Gone — deactivated", endpoint.getId());
            }
            finish(d, endpoint, status, body, "HTTP " + status, ms, retryable, retryAfter);
        } catch (HttpTimeoutException e) {
            finish(d, endpoint, null, null, "Timed out after " + cfg.readTimeout().toSeconds() + "s", elapsed(start), true, null);
        } catch (IOException e) {
            finish(d, endpoint, null, null, "Network error: " + e.getClass().getSimpleName() + " " + e.getMessage(), elapsed(start), true, null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            // leave IN_PROGRESS; the lease expires and another run picks it up
        }
    }

    private void finish(WebhookDelivery d, WebhookEndpoint endpoint, Integer status, String body, String error,
                        long ms, boolean retryable, Duration retryAfter) {
        Instant next = Instant.now().plus(backoff(d.getAttemptCount() + 1, retryAfter));
        tx.executeWithoutResult(s -> {
            boolean dead = d.recordFailure(status, body, error, ms, retryable, next);
            deliveries.save(d);
            if (dead) deadLetters.save(new DeadLetter(d));
        });
        record(d.getStatus() == WebhookDelivery.Status.DEAD ? "dead" : "retry", ms);
        log.info("Webhook {} to {} failed ({}), attempt {}/{} → {}", d.getId(), endpoint.getUrl(), error,
            d.getAttemptCount(), d.getMaxAttempts(), d.getStatus());
    }

    Duration backoff(int attempt, Duration retryAfter) {
        double factor = Math.pow(3, Math.max(0, attempt - 1));
        long ms = (long) Math.min(cfg.maxDelay().toMillis(), cfg.baseDelay().toMillis() * factor);
        ms = (long) (ms * ThreadLocalRandom.current().nextDouble(0.8, 1.2));
        if (retryAfter != null) ms = Math.max(ms, Math.min(retryAfter.toMillis(), cfg.maxDelay().toMillis()));
        return Duration.ofMillis(ms);
    }

    private static Duration parseRetryAfter(String v) {
        try { return Duration.ofSeconds(Long.parseLong(v.trim())); } catch (NumberFormatException e) { return null; }
    }

    private String truncate(String s) {
        if (s == null) return null;
        return s.length() <= cfg.maxResponseBodyChars() ? s : s.substring(0, cfg.maxResponseBodyChars()) + "…";
    }

    private static long elapsed(long startNanos) { return (System.nanoTime() - startNanos) / 1_000_000; }

    private void record(String outcome, long ms) {
        timer(outcome).record(Duration.ofMillis(ms));
    }

    private Timer timer(String outcome) {
        return Timer.builder("webhook.delivery").tag("outcome", outcome).publishPercentileHistogram().register(meters);
    }

    @PreDestroy
    void stop() { kicker.shutdownNow(); }
}
