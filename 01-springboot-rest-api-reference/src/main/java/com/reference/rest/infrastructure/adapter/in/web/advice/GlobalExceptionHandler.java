package com.reference.rest.infrastructure.adapter.in.web.advice;

import com.reference.rest.domain.exception.*;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.jspecify.annotations.NonNull;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Global exception handler — RFC 9457 Problem Details for HTTP APIs.
 * Every exception produces a consistent ProblemDetail JSON body:
 *
 * {
 *   "type":     "https://api.reference.com/errors/<slug>",
 *   "title":    "Human-readable title",
 *   "status":   400,
 *   "detail":   "Actionable explanation for the caller",
 *   "instance": "/api/v1/products/123",
 *   "timestamp": "2024-01-01T00:00:00Z",
 *   ... (extra context fields per error type)
 * }
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final String BASE = "https://api.reference.com/errors";

    // ── 404 Not Found ────────────────────────────────────────────────────────

    @ExceptionHandler(ResourceNotFoundException.class)
    public ProblemDetail handleNotFound(ResourceNotFoundException ex, WebRequest req) {
        log.warn("Resource not found: {}", ex.getMessage());
        ProblemDetail p = problem(HttpStatus.NOT_FOUND, BASE + "/not-found",
            "Resource Not Found", ex.getMessage(), req);
        p.setProperty("resourceType", ex.getResourceType());
        p.setProperty("resourceId",   ex.getResourceId());
        return p;
    }

    // ── 409 Conflict ─────────────────────────────────────────────────────────

    @ExceptionHandler(DuplicateResourceException.class)
    public ProblemDetail handleDuplicate(DuplicateResourceException ex, WebRequest req) {
        log.warn("Duplicate resource: {}", ex.getMessage());
        ProblemDetail p = problem(HttpStatus.CONFLICT, BASE + "/conflict",
            "Resource Already Exists", ex.getMessage(), req);
        p.setProperty("field", ex.getField());
        p.setProperty("value", ex.getValue());
        return p;
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleDataIntegrity(DataIntegrityViolationException ex, WebRequest req) {
        log.warn("Data integrity violation: {}", ex.getMostSpecificCause().getMessage());
        String detail = ex.getMostSpecificCause().getMessage();
        String friendly = detail != null && detail.contains("unique")
            ? "A record with these values already exists"
            : "Data integrity constraint violated";
        ProblemDetail p = problem(HttpStatus.CONFLICT, BASE + "/conflict",
            "Data Integrity Violation", friendly, req);
        return p;
    }

    // ── 422 Business Rule Violations ─────────────────────────────────────────

    @ExceptionHandler(BusinessException.class)
    public ProblemDetail handleBusiness(BusinessException ex, WebRequest req) {
        log.warn("Business rule violation [{}]: {}", ex.getErrorCode(), ex.getMessage());
        ProblemDetail p = problem(HttpStatus.UNPROCESSABLE_CONTENT, BASE + "/business-rule-violation",
            "Business Rule Violation", ex.getMessage(), req);
        p.setProperty("errorCode", ex.getErrorCode());
        return p;
    }

    @ExceptionHandler(InsufficientStockException.class)
    public ProblemDetail handleInsufficientStock(InsufficientStockException ex, WebRequest req) {
        log.warn("Insufficient stock: {}", ex.getMessage());
        ProblemDetail p = problem(HttpStatus.UNPROCESSABLE_CONTENT, BASE + "/insufficient-stock",
            "Insufficient Stock", ex.getMessage(), req);
        p.setProperty("productId",  ex.getProductId());
        p.setProperty("requested",  ex.getRequested());
        p.setProperty("available",  ex.getAvailable());
        return p;
    }

    @ExceptionHandler(InvalidOperationException.class)
    public ProblemDetail handleInvalidOp(InvalidOperationException ex, WebRequest req) {
        log.warn("Invalid operation [{}]: {}", ex.getOperation(), ex.getMessage());
        ProblemDetail p = problem(HttpStatus.UNPROCESSABLE_CONTENT, BASE + "/invalid-operation",
            "Invalid Operation", ex.getMessage(), req);
        p.setProperty("operation", ex.getOperation());
        p.setProperty("reason",    ex.getReason());
        return p;
    }

    // ── 423 Locked (optimistic locking) ──────────────────────────────────────

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleOptimisticLock(OptimisticLockingFailureException ex, WebRequest req) {
        log.warn("Optimistic lock failure: {}", ex.getMessage());
        return problem(HttpStatus.CONFLICT, BASE + "/concurrent-modification",
            "Concurrent Modification",
            "This resource was modified by another request. Fetch the latest version and retry.", req);
    }

    @ExceptionHandler(ResourceLockedException.class)
    public ProblemDetail handleLocked(ResourceLockedException ex, WebRequest req) {
        log.warn("Resource locked: {}", ex.getMessage());
        ProblemDetail p = problem(HttpStatus.LOCKED, BASE + "/resource-locked",
            "Resource Locked", ex.getMessage(), req);
        p.setProperty("resourceType", ex.getResourceType());
        p.setProperty("resourceId",   ex.getResourceId());
        return p;
    }

    // ── 400 Validation ────────────────────────────────────────────────────────

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
        MethodArgumentNotValidException ex, HttpHeaders headers,
        HttpStatusCode status, WebRequest req) {

        Map<String, Object> fieldErrors = new LinkedHashMap<>();
        ex.getBindingResult().getAllErrors().forEach(err -> {
            String field = err instanceof FieldError fe ? fe.getField() : err.getObjectName();
            fieldErrors.put(field, err.getDefaultMessage());
        });

        ProblemDetail p = problem(HttpStatus.BAD_REQUEST, BASE + "/validation-error",
            "Validation Failed", "One or more fields failed validation", req);
        p.setProperty("errors", fieldErrors);
        p.setProperty("errorCount", fieldErrors.size());
        return ResponseEntity.badRequest().body(p);
    }

    /** Raised for validated list bodies (bulk create); fields are reported as {@code [index].field}. */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
        HandlerMethodValidationException ex, HttpHeaders headers,
        HttpStatusCode status, WebRequest req) {

        Map<String, Object> errors = new LinkedHashMap<>();
        ex.getParameterValidationResults().forEach(result -> {
            String index = result instanceof ParameterErrors pe && pe.getContainerIndex() != null
                ? "[" + pe.getContainerIndex() + "]." : "";
            result.getResolvableErrors().forEach(err -> errors.put(
                err instanceof FieldError fe ? index + fe.getField() : result.getMethodParameter().getParameterName(),
                err.getDefaultMessage()));
        });

        ProblemDetail p = problem(HttpStatus.BAD_REQUEST, BASE + "/validation-error",
            "Validation Failed", "One or more fields failed validation", req);
        p.setProperty("errors", errors);
        p.setProperty("errorCount", errors.size());
        return ResponseEntity.badRequest().body(p);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ProblemDetail handleConstraintViolation(ConstraintViolationException ex, WebRequest req) {
        Map<String, String> errors = ex.getConstraintViolations().stream()
            .collect(Collectors.toMap(
                cv -> cv.getPropertyPath().toString(),
                ConstraintViolation::getMessage,
                (a, b) -> a
            ));
        ProblemDetail p = problem(HttpStatus.BAD_REQUEST, BASE + "/validation-error",
            "Validation Failed", "Request parameter validation failed", req);
        p.setProperty("errors", errors);
        return p;
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail handleTypeMismatch(MethodArgumentTypeMismatchException ex, WebRequest req) {
        String detail = "Parameter '%s' must be of type %s but got '%s'"
            .formatted(ex.getName(),
                ex.getRequiredType() != null ? ex.getRequiredType().getSimpleName() : "unknown",
                ex.getValue());
        return problem(HttpStatus.BAD_REQUEST, BASE + "/invalid-parameter",
            "Invalid Parameter Type", detail, req);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
        HttpMessageNotReadableException ex, HttpHeaders headers,
        HttpStatusCode status, WebRequest req) {
        ProblemDetail p = problem(HttpStatus.BAD_REQUEST, BASE + "/malformed-request",
            "Malformed Request Body", "The request body could not be parsed. Check JSON syntax and field types.", req);
        return ResponseEntity.badRequest().body(p);
    }

    @Override
    protected ResponseEntity<Object> handleMissingServletRequestParameter(
        MissingServletRequestParameterException ex, HttpHeaders headers,
        HttpStatusCode status, WebRequest req) {
        ProblemDetail p = problem(HttpStatus.BAD_REQUEST, BASE + "/missing-parameter",
            "Missing Required Parameter",
            "Required parameter '%s' of type %s is missing".formatted(ex.getParameterName(), ex.getParameterType()),
            req);
        p.setProperty("parameter", ex.getParameterName());
        return ResponseEntity.badRequest().body(p);
    }

    // ── 401 Authentication ───────────────────────────────────────────────────

    @ExceptionHandler(BadCredentialsException.class)
    public ProblemDetail handleBadCredentials(BadCredentialsException ex, WebRequest req) {
        return problem(HttpStatus.UNAUTHORIZED, BASE + "/authentication-failed",
            "Authentication Failed", "Invalid username or password", req);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ProblemDetail handleAuth(AuthenticationException ex, WebRequest req) {
        log.warn("Authentication error: {}", ex.getMessage());
        return problem(HttpStatus.UNAUTHORIZED, BASE + "/unauthorized",
            "Authentication Required", ex.getMessage(), req);
    }

    @ExceptionHandler(DisabledException.class)
    public ProblemDetail handleDisabled(DisabledException ex, WebRequest req) {
        return problem(HttpStatus.UNAUTHORIZED, BASE + "/account-disabled",
            "Account Disabled", "This account has been disabled. Contact support.", req);
    }

    @ExceptionHandler(LockedException.class)
    public ProblemDetail handleAccountLocked(LockedException ex, WebRequest req) {
        return problem(HttpStatus.UNAUTHORIZED, BASE + "/account-locked",
            "Account Locked", "Too many failed login attempts. Account is temporarily locked.", req);
    }

    // ── 403 Forbidden ────────────────────────────────────────────────────────

    @ExceptionHandler(AccessDeniedException.class)
    public ProblemDetail handleForbidden(AccessDeniedException ex, WebRequest req) {
        return problem(HttpStatus.FORBIDDEN, BASE + "/forbidden",
            "Access Denied", "You do not have permission to perform this action", req);
    }

    // ── 404 (route not found) ─────────────────────────────────────────────────

    @Override
    protected ResponseEntity<Object> handleNoHandlerFoundException(
        NoHandlerFoundException ex, HttpHeaders headers,
        HttpStatusCode status, WebRequest req) {
        ProblemDetail p = problem(HttpStatus.NOT_FOUND, BASE + "/route-not-found",
            "Route Not Found",
            "%s %s is not a valid endpoint".formatted(ex.getHttpMethod(), ex.getRequestURL()),
            req);
        return ResponseEntity.status(404).body(p);
    }

    // ── 405 Method Not Allowed ────────────────────────────────────────────────

    @Override
    protected ResponseEntity<Object> handleHttpRequestMethodNotSupported(
        HttpRequestMethodNotSupportedException ex, HttpHeaders headers,
        HttpStatusCode status, WebRequest req) {
        ProblemDetail p = problem(HttpStatus.METHOD_NOT_ALLOWED, BASE + "/method-not-allowed",
            "Method Not Allowed",
            "Method %s is not supported. Allowed: %s"
                .formatted(ex.getMethod(), String.join(", ", ex.getSupportedHttpMethods() != null
                    ? ex.getSupportedHttpMethods().stream().map(Object::toString).toList()
                    : java.util.List.of())),
            req);
        return ResponseEntity.status(405).body(p);
    }

    // ── 415 Unsupported Media Type ────────────────────────────────────────────

    @Override
    protected ResponseEntity<Object> handleHttpMediaTypeNotSupported(
        HttpMediaTypeNotSupportedException ex, HttpHeaders headers,
        HttpStatusCode status, WebRequest req) {
        ProblemDetail p = problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, BASE + "/unsupported-media-type",
            "Unsupported Media Type",
            "Content-Type '%s' is not supported".formatted(ex.getContentType()), req);
        return ResponseEntity.status(415).body(p);
    }

    // ── 413 Content Too Large ─────────────────────────────────────────────────

    /** Spring 6.1's ResponseEntityExceptionHandler already maps this exception, so it is overridden, not re-declared. */
    @Override
    protected ResponseEntity<Object> handleMaxUploadSizeExceededException(@NonNull MaxUploadSizeExceededException ex, @NonNull HttpHeaders headers,
                                                                          @NonNull HttpStatusCode status, @NonNull WebRequest req) {
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(problem(HttpStatus.CONTENT_TOO_LARGE, BASE + "/file-too-large",
            "File Too Large",
            "Uploaded file exceeds the maximum allowed size", req));
    }

    // ── 500 Internal Server Error ─────────────────────────────────────────────

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleGeneral(Exception ex, WebRequest req) {
        log.error("Unhandled exception [{}]: {}", ex.getClass().getSimpleName(), ex.getMessage(), ex);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, BASE + "/internal-error",
            "Internal Server Error",
            "An unexpected error occurred. Reference the 'traceId' field when contacting support.", req);
    }

    // ── Builder helper ────────────────────────────────────────────────────────

    private ProblemDetail problem(HttpStatus status, String type, String title, String detail, WebRequest req) {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(status, detail);
        p.setType(URI.create(type));
        p.setTitle(title);
        p.setInstance(URI.create(req.getDescription(false).replace("uri=", "")));
        p.setProperty("timestamp", Instant.now());
        // Include traceId from MDC for correlation with logs
        String traceId = org.slf4j.MDC.get("traceId");
        if (traceId != null) p.setProperty("traceId", traceId);
        return p;
    }
}
