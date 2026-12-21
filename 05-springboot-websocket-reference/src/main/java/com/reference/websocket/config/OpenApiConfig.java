package com.reference.websocket.config;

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
            .info(new Info().title("WebSocket (STOMP) Reference API").version("1.0.0").description("REST companion to the STOMP API.\n\n1. POST /api/v1/auth/token with {\"username\":\"alice\",\"password\":\"Alice@123!\"}\n2. Connect to /ws (SockJS) and send CONNECT with header Authorization: Bearer <token>\n3. Subscribe to /topic/chat/{room}, /topic/presence, /topic/activity, /user/queue/private, /user/queue/errors\n4. Send to /app/chat/{room}, /app/private/{user}, /app/rooms/{room}/join\n\nThe live UI at / does all of this for you."))
            .components(new Components().addSecuritySchemes("bearerAuth",
                new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
            .addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
    }
}
