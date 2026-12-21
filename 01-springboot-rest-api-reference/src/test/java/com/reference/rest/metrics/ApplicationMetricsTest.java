package com.reference.rest.metrics;

import com.reference.rest.infrastructure.metrics.ApplicationMetrics;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Uses the real Prometheus registry: it silently drops meters that a SimpleMeterRegistry would accept. */
class ApplicationMetricsTest {

    private final PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
    private final ApplicationMetrics metrics = new ApplicationMetrics(registry);

    @Test
    void failed_logins_are_exported_after_a_successful_one() {
        metrics.recordLoginSuccess();
        metrics.recordLoginFailure("bad_credentials");

        assertThat(registry.scrape())
            .contains("api_logins_total{status=\"success\"} 1.0")
            .contains("api_logins_total{status=\"failure\"} 1.0")
            .contains("api_auth_failures_total{reason=\"bad_credentials\"} 1.0");
    }

    @Test
    void counters_used_by_alerts_exist_before_the_first_event() {
        assertThat(registry.scrape())
            .contains("api_security_events_total{type=\"token_theft_detected\"} 0.0")
            .contains("api_logins_total{status=\"failure\"} 0.0");
    }
}
