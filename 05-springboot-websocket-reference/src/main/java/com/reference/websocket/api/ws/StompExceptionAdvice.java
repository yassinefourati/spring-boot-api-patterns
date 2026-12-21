package com.reference.websocket.api.ws;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.Message;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.support.MethodArgumentNotValidException;
import org.springframework.messaging.converter.MessageConversionException;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ControllerAdvice;

import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Errors thrown by @MessageMapping methods go back to the sender only, on /user/queue/errors,
 * in a Problem-Details-like shape. The connection stays open.
 */
@ControllerAdvice
public class StompExceptionAdvice {

    private static final Logger log = LoggerFactory.getLogger(StompExceptionAdvice.class);

    @MessageExceptionHandler(MethodArgumentNotValidException.class)
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    public Map<String, Object> invalid(MethodArgumentNotValidException e, Message<?> msg) {
        String detail = e.getBindingResult() == null ? "Invalid payload"
            : e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + ": " + f.getDefaultMessage()).collect(Collectors.joining("; "));
        return StompAuthChannelInterceptor.problem(400, "VALIDATION_FAILED", detail, destination(msg));
    }

    @MessageExceptionHandler({IllegalArgumentException.class, MessageConversionException.class})
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    public Map<String, Object> badRequest(Exception e, Message<?> msg) {
        String detail = e instanceof MessageConversionException ? "Payload must be JSON like {\"content\":\"...\"}" : e.getMessage();
        return StompAuthChannelInterceptor.problem(400, "BAD_REQUEST", detail, destination(msg));
    }

    @MessageExceptionHandler(NoSuchElementException.class)
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    public Map<String, Object> notFound(NoSuchElementException e, Message<?> msg) {
        return StompAuthChannelInterceptor.problem(404, "NOT_FOUND", e.getMessage(), destination(msg));
    }

    @MessageExceptionHandler(AccessDeniedException.class)
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    public Map<String, Object> forbidden(AccessDeniedException e, Message<?> msg) {
        return StompAuthChannelInterceptor.problem(403, "FORBIDDEN", e.getMessage(), destination(msg));
    }

    @MessageExceptionHandler(Exception.class)
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    public Map<String, Object> unexpected(Exception e, Message<?> msg) {
        String errorId = UUID.randomUUID().toString();
        log.error("Unhandled STOMP error {} on {}", errorId, destination(msg), e);
        return StompAuthChannelInterceptor.problem(500, "INTERNAL_ERROR", "Unexpected error (id " + errorId + ")", destination(msg));
    }

    private static String destination(Message<?> msg) {
        return SimpMessageHeaderAccessor.getDestination(msg.getHeaders());
    }
}
