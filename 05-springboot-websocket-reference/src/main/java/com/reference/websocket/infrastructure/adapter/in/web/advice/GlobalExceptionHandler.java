package com.reference.websocket.infrastructure.adapter.in.web.advice;

import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.jspecify.annotations.NonNull;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * RFC 9457 Problem Details for every REST error. Each body has type, title, status,
 * detail, instance, timestamp and (when available) traceId for log correlation.
 * Internal details are never returned to the client; 5xx errors are logged with the traceId.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final String BASE = "https://api.reference.com/errors/";

    @ExceptionHandler(NoSuchElementException.class)
    public ProblemDetail notFound(NoSuchElementException ex, WebRequest req) {
        return problem(HttpStatus.NOT_FOUND, "not-found", "Resource Not Found", ex.getMessage(), req);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail badArgument(IllegalArgumentException ex, WebRequest req) {
        return problem(HttpStatus.BAD_REQUEST, "invalid-argument", "Invalid Request", ex.getMessage(), req);
    }

    @ExceptionHandler(IllegalStateException.class)
    public ProblemDetail conflictState(IllegalStateException ex, WebRequest req) {
        return problem(HttpStatus.CONFLICT, "invalid-state", "Conflict", ex.getMessage(), req);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail integrity(DataIntegrityViolationException ex, WebRequest req) {
        log.warn("Data integrity violation: {}", ex.getMostSpecificCause().getMessage());
        return problem(HttpStatus.CONFLICT, "conflict", "Data Conflict", "The request conflicts with existing data", req);
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail optimisticLock(OptimisticLockingFailureException ex, WebRequest req) {
        return problem(HttpStatus.CONFLICT, "concurrent-modification", "Concurrent Modification",
            "The resource was changed by another request. Reload it and retry.", req);
    }

    @ExceptionHandler(DisabledException.class)
    public ProblemDetail disabled(DisabledException ex, WebRequest req) {
        return problem(HttpStatus.UNAUTHORIZED, "account-disabled", "Account Disabled", "This account is disabled", req);
    }

    @ExceptionHandler(LockedException.class)
    public ProblemDetail locked(LockedException ex, WebRequest req) {
        return problem(HttpStatus.UNAUTHORIZED, "account-locked", "Account Locked", "This account is temporarily locked", req);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ProblemDetail unauthenticated(AuthenticationException ex, WebRequest req) {
        return problem(HttpStatus.UNAUTHORIZED, "authentication-failed", "Authentication Failed", "Invalid username or password", req);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ProblemDetail forbidden(AccessDeniedException ex, WebRequest req) {
        return problem(HttpStatus.FORBIDDEN, "forbidden", "Access Denied", "You do not have permission to perform this action", req);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail typeMismatch(MethodArgumentTypeMismatchException ex, WebRequest req) {
        String type = ex.getRequiredType() == null ? "the expected type" : ex.getRequiredType().getSimpleName();
        return problem(HttpStatus.BAD_REQUEST, "invalid-parameter", "Invalid Parameter",
            "Parameter '%s' must be a valid %s".formatted(ex.getName(), type), req);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ProblemDetail constraintViolation(ConstraintViolationException ex, WebRequest req) {
        Map<String, String> errors = new LinkedHashMap<>();
        ex.getConstraintViolations().forEach(v -> errors.merge(v.getPropertyPath().toString(), v.getMessage(), (a, b) -> a + "; " + b));
        ProblemDetail p = problem(HttpStatus.BAD_REQUEST, "validation-error", "Validation Failed", "One or more parameters are invalid", req);
        p.setProperty("errors", errors);
        return p;
    }

    /** Spring 6.1's ResponseEntityExceptionHandler already maps this exception, so it is overridden, not re-declared. */
    @Override
    protected ResponseEntity<Object> handleMaxUploadSizeExceededException(@NonNull MaxUploadSizeExceededException ex, @NonNull HttpHeaders headers,
                                                                          @NonNull HttpStatusCode status, @NonNull WebRequest req) {
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(problem(HttpStatus.CONTENT_TOO_LARGE, "payload-too-large", "Payload Too Large", "The upload exceeds the maximum allowed size", req));
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(@NonNull MethodArgumentNotValidException ex, @NonNull HttpHeaders headers,
                                                                  @NonNull HttpStatusCode status, @NonNull WebRequest req) {
        Map<String, String> errors = new LinkedHashMap<>();
        ex.getBindingResult().getAllErrors().forEach(e -> errors.merge(
            e instanceof FieldError fe ? fe.getField() : e.getObjectName(), String.valueOf(e.getDefaultMessage()), (a, b) -> a + "; " + b));
        ProblemDetail p = problem(HttpStatus.BAD_REQUEST, "validation-error", "Validation Failed", "One or more fields are invalid", req);
        p.setProperty("errors", errors);
        return ResponseEntity.badRequest().body(p);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(@NonNull HttpMessageNotReadableException ex, @NonNull HttpHeaders headers,
                                                                  @NonNull HttpStatusCode status, @NonNull WebRequest req) {
        return ResponseEntity.badRequest().body(problem(HttpStatus.BAD_REQUEST, "malformed-request", "Malformed Request",
            "The request body could not be parsed", req));
    }

    @Override
    protected ResponseEntity<Object> handleMissingServletRequestParameter(@NonNull MissingServletRequestParameterException ex,
                                                                          @NonNull HttpHeaders headers, @NonNull HttpStatusCode status,
                                                                          @NonNull WebRequest req) {
        return ResponseEntity.badRequest().body(problem(HttpStatus.BAD_REQUEST, "missing-parameter", "Missing Parameter",
            "Required parameter '%s' is missing".formatted(ex.getParameterName()), req));
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail unexpected(Exception ex, WebRequest req) {
        log.error("Unhandled error [traceId={}]", MDC.get("traceId"), ex);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "internal-error", "Internal Server Error",
            "An unexpected error occurred. Quote the traceId when contacting support.", req);
    }

    private ProblemDetail problem(HttpStatus status, String slug, String title, String detail, WebRequest req) {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(status, detail);
        p.setType(URI.create(BASE + slug));
        p.setTitle(title);
        p.setInstance(URI.create(req.getDescription(false).replace("uri=", "")));
        p.setProperty("timestamp", Instant.now());
        if (MDC.get("traceId") != null) p.setProperty("traceId", MDC.get("traceId"));
        return p;
    }
}
