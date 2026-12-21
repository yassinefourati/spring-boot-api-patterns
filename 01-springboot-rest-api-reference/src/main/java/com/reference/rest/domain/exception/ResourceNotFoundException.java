package com.reference.rest.domain.exception;

import java.util.UUID;

public class ResourceNotFoundException extends RuntimeException {

    private final String resourceType;
    private final String resourceId;

    public ResourceNotFoundException(String resourceType, UUID id) {
        super("%s not found with id: %s".formatted(resourceType, id));
        this.resourceType = resourceType;
        this.resourceId = id.toString();
    }

    public ResourceNotFoundException(String resourceType, String field, Object value) {
        super("%s not found with %s: %s".formatted(resourceType, field, value));
        this.resourceType = resourceType;
        this.resourceId = value.toString();
    }

    public String getResourceType() { return resourceType; }
    public String getResourceId() { return resourceId; }
}
