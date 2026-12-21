package com.reference.rest.domain.exception;

public class ResourceLockedException extends RuntimeException {
    private final String resourceType;
    private final String resourceId;

    public ResourceLockedException(String resourceType, String resourceId) {
        super("%s '%s' is locked by a concurrent operation — retry shortly"
            .formatted(resourceType, resourceId));
        this.resourceType = resourceType;
        this.resourceId   = resourceId;
    }

    public String getResourceType() { return resourceType; }
    public String getResourceId()   { return resourceId; }
}
