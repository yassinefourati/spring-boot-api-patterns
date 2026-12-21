package com.reference.kafka.messaging;

/** A downstream dependency is temporarily unavailable. Retried with backoff, then → DLT. */
public class TransientProcessingException extends RuntimeException {
    public TransientProcessingException(String message) { super(message); }
}
