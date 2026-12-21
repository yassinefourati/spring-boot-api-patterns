package com.reference.graphql.domain;

public class NotFoundException extends RuntimeException {
    public NotFoundException(String type, Object id) {
        super(type + " not found: " + id);
    }
}
