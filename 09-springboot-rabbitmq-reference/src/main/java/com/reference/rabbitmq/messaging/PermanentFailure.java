package com.reference.rabbitmq.messaging;

/** The message can never succeed (bad payload, business rule). It is parked immediately, not retried. */
public class PermanentFailure extends RuntimeException {
    public PermanentFailure(String message) { super(message); }
}
