package com.reference.websocket.infrastructure.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Authenticates "Authorization: Bearer <jwt>" requests and seeds the traceId MDC key.
 * When allowQueryToken is true, an access_token query parameter is also accepted:
 * browsers' EventSource API cannot set headers, so SSE needs it. Keep tokens short-lived
 * because query strings can end up in access logs.
 * Not a @Component: SecurityConfig creates it so it is registered in the security chain only once.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final boolean allowQueryToken;

    public JwtAuthenticationFilter(JwtService jwtService, boolean allowQueryToken) {
        this.jwtService = jwtService;
        this.allowQueryToken = allowQueryToken;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest req, @NonNull HttpServletResponse res,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        String traceId = req.getHeader("X-Request-ID");
        if (traceId == null || traceId.isBlank()) traceId = UUID.randomUUID().toString();
        MDC.put("traceId", traceId);
        res.setHeader("X-Request-ID", traceId);
        try {
            String token = extract(req);
            if (token != null && SecurityContextHolder.getContext().getAuthentication() == null) {
                try {
                    Claims claims = jwtService.parse(token);
                    var auth = new UsernamePasswordAuthenticationToken(claims.getSubject(), null, jwtService.authorities(claims));
                    SecurityContextHolder.getContext().setAuthentication(auth);
                    MDC.put("userId", claims.getSubject());
                } catch (JwtException | IllegalArgumentException e) {
                    // invalid or expired token: continue unauthenticated; protected routes answer 401
                }
            }
            chain.doFilter(req, res);
        } finally {
            MDC.clear();
        }
    }

    private String extract(HttpServletRequest req) {
        String header = req.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) return header.substring(7).trim();
        if (allowQueryToken) {
            String q = req.getParameter("access_token");
            if (q != null && !q.isBlank()) return q;
        }
        return null;
    }
}
