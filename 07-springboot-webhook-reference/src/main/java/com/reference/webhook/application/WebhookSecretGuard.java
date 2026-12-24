package com.reference.webhook.application;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/** With the "prod" profile, refuses to start with the default provider secrets: anyone could sign fake events with them. */
@Component
public class WebhookSecretGuard {

    public WebhookSecretGuard(WebhookProperties properties, Environment environment) {
        if (!environment.acceptsProfiles(Profiles.of("prod"))) return;
        check("GITHUB_WEBHOOK_SECRET", properties.incoming().githubSecret());
        check("STRIPE_WEBHOOK_SECRET", properties.incoming().stripeSecret());
        properties.incoming().sources().forEach((source, secret) ->
            check(source.toUpperCase().replace('-', '_') + "_WEBHOOK_SECRET", secret));
    }

    private static void check(String variable, String secret) {
        if (secret == null || secret.isBlank() || secret.equals("CHANGE_ME") || secret.startsWith("changeme-")) {
            throw new IllegalStateException(variable + " is not set: the default secret is public and must not be used in production. "
                + "Set it to the provider's secret, or to a random value if you do not use this provider");
        }
    }
}
