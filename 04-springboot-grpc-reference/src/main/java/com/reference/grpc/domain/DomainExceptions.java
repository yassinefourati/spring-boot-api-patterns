package com.reference.grpc.domain;

public final class DomainExceptions {
    private DomainExceptions() {}

    public static class NotFound extends RuntimeException {
        public NotFound(String type, Object id) { super(type + " not found: " + id); }
    }
    /** Input is syntactically wrong (maps to INVALID_ARGUMENT). */
    public static class Invalid extends RuntimeException {
        public Invalid(String message) { super(message); }
    }
    /** Input is valid but the current state forbids it (maps to FAILED_PRECONDITION). */
    public static class RuleViolation extends RuntimeException {
        public RuleViolation(String message) { super(message); }
    }
    public static class Duplicate extends RuntimeException {
        public Duplicate(String message) { super(message); }
    }
}
