package com.reference.rest.infrastructure.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;

/**
 * 401/403 raised inside the security filter chain never reach @RestControllerAdvice,
 * so these handlers render the same RFC 9457 body the rest of the API uses.
 */
@Component
public class ProblemDetailsAuthHandlers implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final ObjectMapper objectMapper;

    public ProblemDetailsAuthHandlers(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void commence(HttpServletRequest req, HttpServletResponse res, AuthenticationException ex) throws IOException {
        write(req, res, HttpStatus.UNAUTHORIZED, "unauthorized", "Authentication Required",
            "A valid bearer token is required. Obtain one from POST /api/v1/auth/login.");
    }

    @Override
    public void handle(HttpServletRequest req, HttpServletResponse res, AccessDeniedException ex) throws IOException {
        write(req, res, HttpStatus.FORBIDDEN, "forbidden", "Access Denied",
            "You do not have permission to perform this action.");
    }

    private void write(HttpServletRequest req, HttpServletResponse res, HttpStatus status,
                       String slug, String title, String detail) throws IOException {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(status, detail);
        p.setType(URI.create("https://api.reference.com/errors/" + slug));
        p.setTitle(title);
        p.setInstance(URI.create(req.getRequestURI()));
        p.setProperty("timestamp", Instant.now());
        String traceId = MDC.get("traceId");
        if (traceId != null) p.setProperty("traceId", traceId);
        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(res.getOutputStream(), p);
    }
}
