package com.reference.sse.config;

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
            .info(new Info().title("Server-Sent Events Reference API").version("1.0.0").description("Three text/event-stream channels: /api/v1/sse/metrics, /api/v1/sse/notifications, /api/v1/sse/audit (ADMIN).\n\nGet a token from POST /api/v1/auth/token. Browsers pass it as ?access_token=... because EventSource cannot send headers; other clients use Authorization: Bearer.\n\nReconnects send Last-Event-ID and missed events are replayed. The dashboard at / shows all three streams live."))
            .components(new Components().addSecuritySchemes("bearerAuth",
                new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
            .addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
    }
}
