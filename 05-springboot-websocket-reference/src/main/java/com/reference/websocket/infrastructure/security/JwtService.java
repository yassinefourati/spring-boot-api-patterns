package com.reference.websocket.infrastructure.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collection;
import java.util.Date;
import java.util.List;

/**
 * Issues and validates HS256 access tokens. Tokens carry the subject and a "roles" claim,
 * so validating a request needs no database lookup.
 * The secret must be at least 256 bits; supply it through JWT_SECRET in every real environment.
 * With the "prod" profile the application refuses to start with the public default.
 */
@Component
public class JwtService {

    /** The default in application.yml. It is public, so anyone could sign a valid admin token with it. */
    static final String PUBLIC_DEV_SECRET = "3cfa76ef14937c1c0ea519f8fc057a80fcd04a7420f8e8bcd0a7567c272e007b";

    private final SecretKey key;
    private final long expirationMs;
    private final String issuer;

    public JwtService(@Value("${app.jwt.secret}") String secret,
                      @Value("${app.jwt.expiration-ms:900000}") long expirationMs,
                      @Value("${spring.application.name}") String issuer,
                      Environment environment) {
        rejectPublicSecretInProduction(secret, environment);
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expirationMs = expirationMs;
        this.issuer = issuer;
    }

    private static void rejectPublicSecretInProduction(String secret, Environment environment) {
        if (PUBLIC_DEV_SECRET.equals(secret) && environment.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException("JWT_SECRET is not set: the default key is public and must not be used in production. "
                + "Set JWT_SECRET to at least 32 random bytes, e.g. from: openssl rand -hex 32");
        }
    }

    public String issue(String subject, Collection<? extends GrantedAuthority> authorities) {
        Instant now = Instant.now();
        List<String> roles = authorities.stream()
            .map(GrantedAuthority::getAuthority)
            .map(a -> a.startsWith("ROLE_") ? a.substring(5) : a)
            .toList();
        return Jwts.builder()
            .issuer(issuer)
            .subject(subject)
            .claim("roles", roles)
            .issuedAt(Date.from(now))
            .expiration(Date.from(now.plusMillis(expirationMs)))
            .signWith(key)
            .compact();
    }

    public Instant expiryOf(String token) {
        return parse(token).getExpiration().toInstant();
    }

    /** @throws io.jsonwebtoken.JwtException if the token is malformed, forged or expired */
    public Claims parse(String token) {
        return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
    }

    public List<SimpleGrantedAuthority> authorities(Claims claims) {
        Object raw = claims.get("roles");
        if (!(raw instanceof List<?> roles)) return List.of();
        return roles.stream().map(r -> new SimpleGrantedAuthority("ROLE_" + r)).toList();
    }
}
