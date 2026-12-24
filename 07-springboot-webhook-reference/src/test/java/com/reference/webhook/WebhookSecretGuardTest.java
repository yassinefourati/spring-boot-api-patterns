package com.reference.webhook;

import com.reference.webhook.application.WebhookProperties;
import com.reference.webhook.application.WebhookSecretGuard;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebhookSecretGuardTest {

    private static void start(String github, String stripe, String partner, String... profiles) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profiles);
        new WebhookSecretGuard(new WebhookProperties(null, false,
            new WebhookProperties.Incoming(1024, Duration.ofMinutes(5), github, stripe, Map.of("partner-a", partner))), env);
    }

    @Test
    void production_refuses_every_default_secret() {
        assertThatThrownBy(() -> start("changeme-github-secret", "own", "own", "prod")).hasMessageContaining("GITHUB_WEBHOOK_SECRET");
        assertThatThrownBy(() -> start("own", "CHANGE_ME", "own", "prod")).hasMessageContaining("STRIPE_WEBHOOK_SECRET");
        assertThatThrownBy(() -> start("own", "own", "changeme-partner-a", "prod")).hasMessageContaining("PARTNER_A_WEBHOOK_SECRET");
        assertThatThrownBy(() -> start("", "own", "own", "prod")).hasMessageContaining("GITHUB_WEBHOOK_SECRET");
    }

    @Test
    void production_accepts_own_secrets_and_development_the_defaults() {
        assertThatCode(() -> start("own", "own", "own", "prod")).doesNotThrowAnyException();
        assertThatCode(() -> start("changeme-github-secret", "changeme-stripe-secret", "changeme-partner-a")).doesNotThrowAnyException();
    }
}
