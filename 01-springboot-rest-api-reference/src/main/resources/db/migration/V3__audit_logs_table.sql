-- V3: audit log query indexes (table created in V1).
-- AuditLogAdapter writes: entity_type, entity_id, action, old_value, new_value,
-- performed_by, performed_at, ip_address, request_id.
CREATE INDEX IF NOT EXISTS idx_audit_entity_time ON audit_logs (entity_type, entity_id, performed_at DESC);
CREATE INDEX IF NOT EXISTS idx_audit_new_value   ON audit_logs USING GIN (new_value);
COMMENT ON TABLE audit_logs IS 'Append-only audit trail of entity mutations (secrets redacted)';
