package com.reference.rest.application.port.out;

import java.util.UUID;

public interface AuditLogPort {

    void log(String entityType, String entityId, String action,
             Object oldValue, Object newValue, UUID performedBy,
             String ipAddress, String requestId);
}
