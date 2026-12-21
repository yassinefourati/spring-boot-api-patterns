package com.reference.rest.infrastructure.adapter.out.audit;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reference.rest.application.port.out.AuditLogPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Writes audit rows asynchronously so auditing never slows or fails a business request.
 * Secrets (password hashes, tokens) are stripped from the snapshots before storage.
 */
@Component
public class AuditLogAdapter implements AuditLogPort {

    private static final Logger log = LoggerFactory.getLogger(AuditLogAdapter.class);
    private static final Set<String> REDACTED = Set.of("passwordHash", "password", "token", "refreshToken", "secret");

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public AuditLogAdapter(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    @Async
    public void log(String entityType, String entityId, String action, Object oldValue, Object newValue,
                    UUID performedBy, String ipAddress, String requestId) {
        try {
            jdbc.update("""
                INSERT INTO audit_logs (entity_type, entity_id, action, old_value, new_value,
                                        performed_by, ip_address, request_id)
                VALUES (?, ?, ?, ?::jsonb, ?::jsonb, ?, ?, ?)
                """,
                entityType, entityId, action, toJson(oldValue), toJson(newValue), performedBy, ipAddress, requestId);
        } catch (Exception e) {
            log.error("Audit write failed [{} {} {}]: {}", action, entityType, entityId, e.getMessage());
        }
    }

    private String toJson(Object value) throws Exception {
        if (value == null) return null;
        Map<String, Object> map = objectMapper.convertValue(value, new TypeReference<>() {});
        REDACTED.forEach(map::remove);
        return objectMapper.writeValueAsString(map);
    }
}
