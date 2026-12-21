package com.reference.rest.infrastructure.metrics;

import io.micrometer.core.instrument.*;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Custom business metrics for Prometheus/Grafana.
 *
 * Metrics exposed:
 *  - api_logins_total{status}           Counter — login attempts by outcome
 *  - api_products_total{operation}      Counter — product CRUD operations
 *  - api_stock_adjustments_total{type}  Counter — inventory adjustments
 *  - api_active_users                   Gauge   — current logged-in users (approximate)
 *  - api_file_uploads_total{provider}   Counter — file uploads by storage provider
 *  - api_auth_failures_total{reason}    Counter — auth failures by reason
 *
 * Usage: inject ApplicationMetrics and call metric methods from service layer.
 */
@Component
public class ApplicationMetrics {

    private final MeterRegistry registry;
    private final AtomicInteger activeUsers = new AtomicInteger(0);

    public ApplicationMetrics(MeterRegistry registry) {
        this.registry = registry;

        // Gauge — reads activeUsers atomically
        Gauge.builder("api.active_users", activeUsers, AtomicInteger::get)
            .description("Approximate number of users with valid refresh tokens")
            .register(registry);

        // Start these at 0: a counter that first appears with its first event is invisible to increase()/rate(),
        // so an alert would miss the first token theft or login failure after every restart.
        registry.counter("api.security_events", "type", "token_theft_detected");
        registry.counter("api.logins", "status", "success");
        registry.counter("api.logins", "status", "failure");
        registry.counter("api.token_refreshes");
        for (String reason : new String[]{"bad_credentials", "account_disabled", "account_locked", "unknown"}) {
            registry.counter("api.auth_failures", "reason", reason);
        }
        for (String operation : new String[]{"create", "update", "delete", "bulk_create"}) {
            registry.counter("api.products", "operation", operation);
        }
    }

    // ── Auth metrics ──────────────────────────────────────────────────────────

    public void recordLoginSuccess() {
        Counter.builder("api.logins")
            .tag("status", "success")
            .description("Total login attempts")
            .register(registry).increment();
        activeUsers.incrementAndGet();
    }

    public void recordLoginFailure(String reason) {
        // Same tag keys as for success: Prometheus drops a meter whose keys differ. The reason is in api.auth_failures.
        Counter.builder("api.logins")
            .tag("status", "failure")
            .register(registry).increment();

        Counter.builder("api.auth_failures")
            .tag("reason", reason)
            .description("Authentication failures by reason")
            .register(registry).increment();
    }

    public void recordLogout() {
        Counter.builder("api.logouts")
            .register(registry).increment();
        activeUsers.updateAndGet(v -> Math.max(0, v - 1));
    }

    public void recordTokenRefresh() {
        Counter.builder("api.token_refreshes")
            .register(registry).increment();
    }

    public void recordTokenTheftDetected() {
        Counter.builder("api.security_events")
            .tag("type", "token_theft_detected")
            .description("Security events requiring attention")
            .register(registry).increment();
    }

    // ── Product metrics ───────────────────────────────────────────────────────

    public void recordProductOperation(String operation) {
        Counter.builder("api.products")
            .tag("operation", operation)
            .description("Product CRUD operations")
            .register(registry).increment();
    }

    public void recordStockAdjustment(String type, int quantity) {
        Counter.builder("api.stock_adjustments")
            .tag("type", type)
            .description("Stock adjustment operations")
            .register(registry).increment();

        DistributionSummary.builder("api.stock_adjustment_quantity")
            .tag("type", type)
            .description("Distribution of stock adjustment quantities")
            .publishPercentileHistogram()
            .register(registry).record(Math.abs(quantity));
    }

    // ── File metrics ──────────────────────────────────────────────────────────

    public void recordFileUpload(String provider, long sizeBytes) {
        Counter.builder("api.file_uploads")
            .tag("provider", provider)
            .description("File uploads by storage provider")
            .register(registry).increment();

        DistributionSummary.builder("api.file_upload_size_bytes")
            .tag("provider", provider)
            .description("Distribution of uploaded file sizes in bytes")
            .publishPercentileHistogram()
            .register(registry).record(sizeBytes);
    }

    public void recordFileDownload(String provider) {
        Counter.builder("api.file_downloads")
            .tag("provider", provider)
            .register(registry).increment();
    }

    public void recordVirusScanResult(boolean clean) {
        Counter.builder("api.virus_scans")
            .tag("result", clean ? "clean" : "infected")
            .register(registry).increment();
    }

    // ── User metrics ──────────────────────────────────────────────────────────

    public void recordUserCreated() {
        Counter.builder("api.users")
            .tag("operation", "created")
            .register(registry).increment();
    }

    public void recordEmailVerification(boolean success) {
        Counter.builder("api.email_verifications")
            .tag("result", success ? "success" : "failure")
            .register(registry).increment();
    }

    public void recordPasswordReset() {
        Counter.builder("api.password_resets")
            .register(registry).increment();
    }
}
