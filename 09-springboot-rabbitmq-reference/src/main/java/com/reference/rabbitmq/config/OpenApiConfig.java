package com.reference.rabbitmq.config;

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
            .info(new Info().title("RabbitMQ Reference API").version("1.0.0").description("All four exchange types (direct, topic, fanout, headers), request/reply, publisher confirms and returns, manual acks with idempotent consumers, delayed retries through a TTL queue, and a parking lot with replay.\n\n/api/messages/** needs any user token; /api/rabbitmq/** needs ADMIN. Get tokens from POST /api/v1/auth/token. RabbitMQ management UI: http://localhost:15672 (guest/guest)."))
            .components(new Components().addSecuritySchemes("bearerAuth",
                new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
            .addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
    }
}
