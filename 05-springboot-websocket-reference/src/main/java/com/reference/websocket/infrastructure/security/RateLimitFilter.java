package com.reference.websocket.infrastructure.security;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Token-bucket rate limiting per client address: a strict bucket for the token endpoint
 * (brute-force protection) and a general bucket for everything else except actuator.
 * Buckets live in memory, which is correct for one instance; share them through Redis
 * (bucket4j-redis) when running several replicas.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final long loginPerMinute;
    private final long apiPerMinute;
    private final boolean trustForwardedHeader;

    public RateLimitFilter(long loginPerMinute, long apiPerMinute, boolean trustForwardedHeader) {
        this.loginPerMinute = loginPerMinute;
        this.apiPerMinute = apiPerMinute;
        this.trustForwardedHeader = trustForwardedHeader;
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest req) {
        String p = req.getRequestURI();
        return p.startsWith("/actuator") || p.startsWith("/swagger-ui") || p.startsWith("/api-docs");
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest req, @NonNull HttpServletResponse res,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        boolean login = req.getRequestURI().equals("/api/v1/auth/token");
        String key = (login ? "login:" : "api:") + client(req);
        Bucket bucket = buckets.computeIfAbsent(key, k -> newBucket(login ? loginPerMinute : apiPerMinute));
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        res.setHeader("X-RateLimit-Remaining", String.valueOf(probe.getRemainingTokens()));
        if (probe.isConsumed()) {
            chain.doFilter(req, res);
            return;
        }
        long retry = TimeUnit.NANOSECONDS.toSeconds(probe.getNanosToWaitForRefill()) + 1;   // round up: retrying earlier would fail again
        res.setHeader("Retry-After", String.valueOf(retry));
        res.setStatus(429);
        res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        res.getWriter().write("{\"type\":\"https://api.reference.com/errors/rate-limit-exceeded\",\"title\":\"Too Many Requests\","
            + "\"status\":429,\"detail\":\"Rate limit exceeded. Retry after " + retry + " seconds.\"}");
    }

    private Bucket newBucket(long perMinute) {
        return Bucket.builder()
            .addLimit(Bandwidth.builder().capacity(perMinute).refillGreedy(perMinute, Duration.ofMinutes(1)).build())
            .build();
    }

    private String client(HttpServletRequest req) {
        if (trustForwardedHeader) {
            String xff = req.getHeader("X-Forwarded-For");
            if (xff != null && !xff.isBlank()) return xff.split(",")[0].trim();
        }
        return req.getRemoteAddr();
    }
}
