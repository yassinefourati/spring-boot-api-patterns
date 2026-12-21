package com.reference.rest.infrastructure.adapter.in.web.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "Refresh token issued at login or by the last refresh")
public record RefreshTokenRequest(
    @NotBlank(message = "Refresh token is required") String refreshToken
) {}
