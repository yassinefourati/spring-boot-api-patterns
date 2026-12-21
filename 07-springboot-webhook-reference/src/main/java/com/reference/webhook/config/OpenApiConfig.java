package com.reference.webhook.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Swagger UI at /swagger-ui.html. Click "Authorize" and paste the accessToken from POST /api/v1/auth/token. */
@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI openApi() {
        return new OpenAPI()
            .info(new Info().title("Webhook Reference API").version("1.0.0").description("Outgoing: register endpoints, publish events, signed deliveries with retries and a dead-letter queue.\nIncoming: GitHub, Stripe and generic partner receivers with HMAC verification and idempotency.\n\nOutgoing request headers: X-Webhook-Id, X-Webhook-Event-Id, X-Webhook-Event, X-Webhook-Attempt, X-Webhook-Timestamp, X-Webhook-Signature: sha256=HMAC_SHA256(secret, timestamp + '.' + body).\n\nManagement endpoints (/api/webhooks/**) need an ADMIN token from POST /api/v1/auth/token."))
            .components(new Components().addSecuritySchemes("bearerAuth",
                new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
            .addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
    }
}
