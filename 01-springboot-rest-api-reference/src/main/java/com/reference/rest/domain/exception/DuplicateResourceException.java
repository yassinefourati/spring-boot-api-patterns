package com.reference.rest.domain.exception;

public class DuplicateResourceException extends RuntimeException {

    private final String field;
    private final Object value;

    public DuplicateResourceException(String resourceType, String field, Object value) {
        super("%s already exists with %s: %s".formatted(resourceType, field, value));
        this.field = field;
        this.value = value;
    }

    public String getField() { return field; }
    public Object getValue() { return value; }
}
