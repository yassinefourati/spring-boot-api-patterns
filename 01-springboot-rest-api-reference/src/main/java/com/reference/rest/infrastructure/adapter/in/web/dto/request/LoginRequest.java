package com.reference.rest.infrastructure.adapter.in.web.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "Login credentials (username or email)")
public record LoginRequest(
    @NotBlank(message = "Username is required") @Size(max = 255)
    @Schema(example = "admin") String username,
    @NotBlank(message = "Password is required") @Size(max = 128)
    @Schema(example = "Admin@123!") String password
) {}
