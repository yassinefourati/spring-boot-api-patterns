package com.reference.rest.infrastructure.security.filter;

import com.reference.rest.infrastructure.security.util.JwtUtil;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.jspecify.annotations.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * JWT authentication filter.
 *
 * Executed once per request before the Spring Security filter chain.
 * Extracts Bearer token from Authorization header, validates it, and
 * sets the SecurityContext so downstream @PreAuthorize annotations work.
 *
 * Also seeds MDC with traceId (userId or random UUID) for structured logging
 * correlation — appears in log output and RFC 9457 error responses.
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);
    private static final String BEARER_PREFIX = "Bearer ";
    private static final String AUTH_HEADER   = "Authorization";
    private static final String REQUEST_ID    = "X-Request-ID";

    private final JwtUtil jwtUtil;
    private final UserDetailsService userDetailsService;

    // Explicit constructor — no Lombok so SecurityConfig injection is unambiguous
    public JwtAuthenticationFilter(JwtUtil jwtUtil, UserDetailsService userDetailsService) {
        this.jwtUtil = jwtUtil;
        this.userDetailsService = userDetailsService;
    }

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain) throws ServletException, IOException {

        // Seed traceId into MDC for log correlation + RFC 9457 error responses
        String traceId = request.getHeader(REQUEST_ID);
        if (traceId == null || traceId.isBlank()) traceId = UUID.randomUUID().toString();
        MDC.put("traceId", traceId);
        response.setHeader(REQUEST_ID, traceId);

        try {
            String jwt = extractBearerToken(request);

            if (jwt != null && SecurityContextHolder.getContext().getAuthentication() == null) {
                authenticateRequest(jwt, request);
            }

            filterChain.doFilter(request, response);
        } finally {
            MDC.clear(); // Always clear MDC to prevent thread-local leaks in thread pools
        }
    }

    private void authenticateRequest(String jwt, HttpServletRequest request) {
        try {
            String username = jwtUtil.extractUsername(jwt);
            if (username == null || username.isBlank()) return;

            UserDetails userDetails = userDetailsService.loadUserByUsername(username);

            if (!jwtUtil.isAccessTokenValid(jwt, userDetails)) {
                log.debug("JWT token invalid for user: {}", username);
                return;
            }

            UsernamePasswordAuthenticationToken authToken =
                new UsernamePasswordAuthenticationToken(
                    userDetails, null, userDetails.getAuthorities());
            authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authToken);

            // Add userId to MDC so it appears in all logs for this request
            MDC.put("userId", username);
            log.debug("Authenticated: {} [{}]", username, request.getRequestURI());

        } catch (Exception e) {
            // Log but don't throw — unauthenticated requests reach Spring Security
            // which returns 401 via the AuthenticationEntryPoint
            log.debug("JWT validation failed: {}", e.getMessage());
        }
    }

    private String extractBearerToken(HttpServletRequest request) {
        String header = request.getHeader(AUTH_HEADER);
        if (StringUtils.hasText(header) && header.startsWith(BEARER_PREFIX)) {
            return header.substring(BEARER_PREFIX.length()).trim();
        }
        return null;
    }
}
