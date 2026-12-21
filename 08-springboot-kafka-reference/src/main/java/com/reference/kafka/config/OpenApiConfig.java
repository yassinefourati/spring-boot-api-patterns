package com.reference.kafka.config;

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
            .info(new Info().title("Kafka Reference API").version("1.0.0").description("Event-driven flow with a transactional outbox, idempotent consumers, retries with backoff, dead-letter topics, replay and schema versioning.\n\nTry it: POST /api/orders, then GET /api/orders/{id} to watch the status change as consumers process order.created; POST /api/orders/{id}/payments to emit payment.completed.\n\nTopics: user.created, order.created, payment.completed (+ .DLT each). Kafka UI: http://localhost:8080 when started with docker-compose.infra.yml.\n\n/api/kafka/** needs an ADMIN token; /api/orders and /api/events need any user token from POST /api/v1/auth/token."))
            .components(new Components().addSecuritySchemes("bearerAuth",
                new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
            .addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
    }
}
