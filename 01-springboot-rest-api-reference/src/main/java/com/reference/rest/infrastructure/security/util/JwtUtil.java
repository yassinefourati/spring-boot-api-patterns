package com.reference.rest.infrastructure.security.util;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

@Slf4j
@Component
public class JwtUtil {

    private static final String TYPE_CLAIM = "type";
    private static final String ACCESS     = "access";
    private static final String REFRESH    = "refresh";

    /** The default in application.yml. It is public, so anyone could sign a valid admin token with it. */
    static final String PUBLIC_DEV_SECRET = "3cfa76ef14937c1c0ea519f8fc057a80fcd04a7420f8e8bcd0a7567c272e007b";

    private final SecretKey signingKey;
    private final long expirationMs;
    private final long refreshExpirationMs;

    public JwtUtil(
            @Value("${app.jwt.secret}") String secret,
            @Value("${app.jwt.expiration-ms}") long expirationMs,
            @Value("${app.jwt.refresh-expiration-ms}") long refreshExpirationMs,
            Environment environment) {
        rejectPublicSecretInProduction(secret, environment);
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expirationMs = expirationMs;
        this.refreshExpirationMs = refreshExpirationMs;
    }

    private static void rejectPublicSecretInProduction(String secret, Environment environment) {
        if (PUBLIC_DEV_SECRET.equals(secret) && environment.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException("JWT_SECRET is not set: the default key is public and must not be used in production. "
                + "Set JWT_SECRET to at least 32 random bytes, e.g. from: openssl rand -hex 32");
        }
    }

    public String generateAccessToken(UserDetails userDetails, UUID userId, Map<String, Object> extraClaims) {
        return buildToken(userDetails.getUsername(), userId, ACCESS, extraClaims, expirationMs);
    }

    public String generateRefreshToken(UserDetails userDetails, UUID userId) {
        return buildToken(userDetails.getUsername(), userId, REFRESH, Map.of(), refreshExpirationMs);
    }

    private String buildToken(String subject, UUID userId, String type, Map<String, Object> extraClaims, long expiryMs) {
        Instant now = Instant.now();
        return Jwts.builder()
                .id(UUID.randomUUID().toString())   // iat/exp have 1 s precision: without a jti two tokens could be identical
                .claims(extraClaims)
                .subject(subject)
                .claim(TYPE_CLAIM, type)
                .claim("uid", userId.toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusMillis(expiryMs)))
                .signWith(signingKey)
                .compact();
    }

    /** True only for an access token: a refresh token must not open the API, it is only good for /auth/refresh. */
    public boolean isAccessTokenValid(String token, UserDetails userDetails) {
        try {
            String username = extractUsername(token);
            String type = extractClaim(token, claims -> claims.get(TYPE_CLAIM, String.class));
            return ACCESS.equals(type) && username.equals(userDetails.getUsername()) && !isTokenExpired(token);
        } catch (JwtException e) {
            log.warn("Invalid JWT token: {}", e.getMessage());
            return false;
        }
    }

    public String extractUsername(String token) {
        return extractClaim(token, Claims::getSubject);
    }

    public UUID extractUserId(String token) {
        String uid = extractClaim(token, claims -> claims.get("uid", String.class));
        return UUID.fromString(uid);
    }

    public Instant extractExpiration(String token) {
        return extractClaim(token, Claims::getExpiration).toInstant();
    }

    private boolean isTokenExpired(String token) {
        return extractExpiration(token).isBefore(Instant.now());
    }

    private <T> T extractClaim(String token, Function<Claims, T> claimsResolver) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        return claimsResolver.apply(claims);
    }
}
