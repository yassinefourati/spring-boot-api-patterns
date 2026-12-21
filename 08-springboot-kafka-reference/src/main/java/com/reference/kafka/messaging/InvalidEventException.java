package com.reference.kafka.messaging;

/** The record can never be processed (malformed, unknown version, violates invariants). Not retried → DLT. */
public class InvalidEventException extends RuntimeException {
    public InvalidEventException(String message) { super(message); }
    public InvalidEventException(String message, Throwable cause) { super(message, cause); }
}
