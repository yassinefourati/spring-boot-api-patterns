package com.reference.rest.infrastructure.config;

import io.swagger.v3.oas.models.*;
import io.swagger.v3.oas.models.examples.Example;
import io.swagger.v3.oas.models.info.*;
import io.swagger.v3.oas.models.security.*;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Map;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
            .info(new Info()
                .title("Spring Boot REST API Reference")
                .version("1.0.0")
                .description("""
                    ## Production-grade REST API Reference
                    
                    Demonstrates all RESTful patterns:
                    - Full CRUD for Products and Users
                    - JWT authentication with refresh token rotation
                    - Role-based access control (ADMIN, MANAGER, USER)
                    - Pagination, filtering, sorting, full-text search
                    - Stock management (adjust, reserve, release)
                    - Bulk operations (create, delete)
                    - RFC 9457 Problem Details error responses
                    - Rate limiting (5/min on login, 100/min on API)
                    
                    ### Authentication
                    1. `POST /api/v1/auth/login` → get access + refresh token
                    2. Add `Authorization: Bearer <accessToken>` to requests
                    3. `POST /api/v1/auth/refresh` before access token expires (15 min)

                    ### Versioning
                    URI versioning: `/api/v1/**` (stable) and `/api/v2/products` (new response shape).
                    Every response carries an `API-Version` header.
                    
                    ### Demo credentials
                    | Username | Password | Role  |
                    |----------|----------|-------|
                    | admin    | Admin@123!   | ADMIN   |
                    | manager  | Manager@123! | MANAGER |
                    | alice    | Alice@123!   | USER    |
                    """)
                .contact(new Contact().name("Reference Team").email("team@reference.com"))
                .license(new License().name("MIT").url("https://opensource.org/licenses/MIT")))
            .servers(List.of(
                new Server().url("http://localhost:8081").description("Local development"),
                new Server().url("https://api.reference.com").description("Production")))
            .components(new Components()
                .addSecuritySchemes("bearerAuth", new SecurityScheme()
                    .type(SecurityScheme.Type.HTTP)
                    .scheme("bearer")
                    .bearerFormat("JWT")
                    .description("JWT access token obtained from POST /api/v1/auth/login"))
                .addExamples("ProductCreated", new Example()
                    .value(Map.of(
                        "id", "550e8400-e29b-41d4-a716-446655440000",
                        "sku", "LAPTOP-001",
                        "name", "ProBook Laptop 15\"",
                        "price", 1299.99,
                        "stockQuantity", 50,
                        "inStock", true,
                        "category", "Electronics",
                        "active", true
                    )))
                .addExamples("ValidationError", new Example()
                    .value(Map.of(
                        "type", "https://api.reference.com/errors/validation-error",
                        "title", "Validation Failed",
                        "status", 400,
                        "detail", "One or more fields failed validation",
                        "errors", Map.of(
                            "sku", "SKU must contain only uppercase letters, digits, and hyphens",
                            "price", "Price must be greater than 0"
                        )
                    )))
                .addExamples("NotFound", new Example()
                    .value(Map.of(
                        "type", "https://api.reference.com/errors/not-found",
                        "title", "Resource Not Found",
                        "status", 404,
                        "detail", "Product with id '550e8400-e29b-41d4-a716-446655440000' not found",
                        "resourceType", "Product",
                        "resourceId", "550e8400-e29b-41d4-a716-446655440000"
                    )))
                .addExamples("Unauthorized", new Example()
                    .value(Map.of(
                        "type", "https://api.reference.com/errors/authentication-failed",
                        "title", "Authentication Failed",
                        "status", 401,
                        "detail", "Invalid username or password"
                    )))
            )
            .addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
    }
}
