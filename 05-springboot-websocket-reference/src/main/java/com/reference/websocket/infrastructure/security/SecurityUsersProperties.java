package com.reference.websocket.infrastructure.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Accounts allowed to request tokens from this service.
 * Configured under app.security.users (passwords overridable by environment variables).
 * In production, replace this with your identity provider: point JwtService at its
 * signing key/JWKS, or reuse project 01's database-backed user store.
 */
@ConfigurationProperties(prefix = "app.security")
public record SecurityUsersProperties(List<UserAccount> users) {
    public record UserAccount(String username, String password, List<String> roles) {}
}
