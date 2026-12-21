package com.reference.graphql.config;

import com.reference.graphql.domain.BusinessRuleException;
import com.reference.graphql.domain.NotFoundException;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.schema.DataFetchingEnvironment;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.graphql.execution.DataFetcherExceptionResolverAdapter;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Maps exceptions to GraphQL errors with a stable "classification" and extensions.
 * Authentication/authorization failures are already mapped to UNAUTHORIZED / FORBIDDEN
 * by Spring for GraphQL's security resolver. Unknown failures never leak internals:
 * the client receives an errorId that matches the server log entry.
 */
@Component
public class GraphqlErrorResolver extends DataFetcherExceptionResolverAdapter {

    private static final Logger log = LoggerFactory.getLogger(GraphqlErrorResolver.class);

    @Override
    protected GraphQLError resolveToSingleError(Throwable ex, DataFetchingEnvironment env) {
        if (ex instanceof NotFoundException) return error(env, ErrorType.NOT_FOUND, ex.getMessage(), Map.of());
        if (ex instanceof BusinessRuleException b) return error(env, ErrorType.BAD_REQUEST, b.getMessage(), Map.of("code", b.getCode()));
        if (ex instanceof ConstraintViolationException cv) {
            Map<String, Object> fields = cv.getConstraintViolations().stream().collect(Collectors.toMap(
                v -> v.getPropertyPath().toString(), v -> v.getMessage(), (a, b) -> a + "; " + b));
            return error(env, ErrorType.BAD_REQUEST, "Validation failed", Map.of("code", "VALIDATION", "fields", fields));
        }
        if (ex instanceof OptimisticLockingFailureException) {
            return error(env, ErrorType.BAD_REQUEST, "Concurrent update, please retry", Map.of("code", "CONFLICT"));
        }
        if (ex.getClass().getName().startsWith("org.springframework.security")) {
            return null;   // let the security resolver classify it
        }
        String errorId = UUID.randomUUID().toString();
        log.error("GraphQL error {} at {}", errorId, env.getExecutionStepInfo().getPath(), ex);
        return error(env, ErrorType.INTERNAL_ERROR, "Internal error", Map.of("errorId", errorId));
    }

    private GraphQLError error(DataFetchingEnvironment env, ErrorType type, String message, Map<String, Object> ext) {
        return GraphqlErrorBuilder.newError(env).errorType(type).message(message).extensions(ext).build();
    }
}
