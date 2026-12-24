package com.reference.grpc.endpoint;

import com.reference.grpc.domain.DomainExceptions.*;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.springframework.grpc.server.advice.GrpcAdvice;
import org.springframework.grpc.server.advice.GrpcExceptionHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;

import java.util.UUID;

/**
 * Maps exceptions to gRPC status codes. Unary calls go through @GrpcAdvice; streaming
 * handlers call {@link #toStatus(Throwable)} directly because they report errors per message.
 */
@GrpcAdvice
public class GrpcErrors {

    private static final Logger log = LoggerFactory.getLogger(GrpcErrors.class);

    @GrpcExceptionHandler
    public StatusRuntimeException handle(Exception e) {
        return toStatus(e).asRuntimeException();
    }

    public static Status toStatus(Throwable e) {
        if (e instanceof StatusRuntimeException sre) return sre.getStatus();
        if (e instanceof NotFound) return Status.NOT_FOUND.withDescription(e.getMessage());
        if (e instanceof Invalid) return Status.INVALID_ARGUMENT.withDescription(e.getMessage());
        if (e instanceof Duplicate) return Status.ALREADY_EXISTS.withDescription(e.getMessage());
        if (e instanceof RuleViolation) return Status.FAILED_PRECONDITION.withDescription(e.getMessage());
        if (e instanceof OptimisticLockingFailureException) return Status.ABORTED.withDescription("Concurrent update, retry");
        String errorId = UUID.randomUUID().toString();
        log.error("gRPC failure errorId={}", errorId, e);
        return Status.INTERNAL.withDescription("Internal error, errorId=" + errorId);
    }
}
