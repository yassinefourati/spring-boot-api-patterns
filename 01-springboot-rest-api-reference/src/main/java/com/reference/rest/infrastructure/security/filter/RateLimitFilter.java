package com.reference.rest.infrastructure.security.filter;

import com.reference.rest.infrastructure.config.RateLimitConfig;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

/**
 * Applies the rate-limit policies and sets X-RateLimit-* / Retry-After headers.
 * The client key is the remote address. X-Forwarded-For is honoured only when
 * app.rate-limit.trust-forwarded-header=true (behind a trusted proxy); trusting
 * it otherwise lets any client pick its own bucket and bypass the limit.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private final RateLimitConfig limits;
    private final boolean trustForwardedHeader;

    public RateLimitFilter(RateLimitConfig limits,
                           @Value("${app.rate-limit.trust-forwarded-header:false}") boolean trustForwardedHeader) {
        this.limits = limits;
        this.trustForwardedHeader = trustForwardedHeader;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest req, @NonNull HttpServletResponse res,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        String path = req.getRequestURI();
        if (!path.startsWith("/api/")) {
            chain.doFilter(req, res);
            return;
        }
        String client = clientKey(req);
        Bucket bucket;
        if (path.equals("/api/v1/auth/login") || path.equals("/api/v1/auth/forgot-password")) {
            bucket = limits.loginBucket(client);
        } else if (path.endsWith("/bulk")) {
            bucket = limits.bulkBucket(client);
        } else {
            bucket = limits.apiBucket(client);
        }

        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        res.setHeader("X-RateLimit-Remaining", String.valueOf(probe.getRemainingTokens()));
        if (probe.isConsumed()) {
            chain.doFilter(req, res);
            return;
        }
        long retryAfter = TimeUnit.NANOSECONDS.toSeconds(probe.getNanosToWaitForRefill()) + 1;   // round up: retrying earlier would fail again
        res.setHeader("Retry-After", String.valueOf(retryAfter));
        res.setHeader("X-RateLimit-Retry-After-Seconds", String.valueOf(retryAfter));
        res.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        res.getWriter().write("""
            {"type":"https://api.reference.com/errors/rate-limit-exceeded","title":"Too Many Requests",\
            "status":429,"detail":"Rate limit exceeded. Retry after %d seconds.","instance":"%s"}"""
            .formatted(retryAfter, path));
    }

    private String clientKey(HttpServletRequest req) {
        if (trustForwardedHeader) {
            String xff = req.getHeader("X-Forwarded-For");
            if (xff != null && !xff.isBlank()) return xff.split(",")[0].trim();
        }
        return req.getRemoteAddr();
    }
}
