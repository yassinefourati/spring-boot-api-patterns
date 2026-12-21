package com.reference.fileapi.config;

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
            .info(new Info().title("File API Reference").version("1.0.0").description("Upload pipeline: stream to disk while hashing → detect the real type from the bytes → allow-list → ClamAV scan → store (MinIO / S3 / Azure / local) → thumbnail → metadata.\n\nDownloads support ETag (304) and byte ranges (206). Users see only their own files; ADMIN sees all.\n\nLarge files: POST /api/files/uploads for a presigned PUT URL, upload directly to storage, then POST /api/files/uploads/{id}/complete.\n\nGet a token from POST /api/v1/auth/token (alice / Alice@123!)."))
            .components(new Components().addSecuritySchemes("bearerAuth",
                new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
            .addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
    }
}
