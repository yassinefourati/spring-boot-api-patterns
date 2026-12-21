package com.reference.rest.infrastructure.adapter.in.web.dto.response;

import lombok.Builder;
import lombok.Data;

import java.time.Instant;

@Data
@Builder
public class AuthResponse {
    private String accessToken;
    private String refreshToken;
    private String tokenType;
    private Instant expiresAt;
    private UserResponse user;
}
