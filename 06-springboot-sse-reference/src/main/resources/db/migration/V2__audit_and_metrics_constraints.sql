UPDATE audit_events SET created_at = NOW() WHERE created_at IS NULL;
ALTER TABLE audit_events ALTER COLUMN created_at SET NOT NULL;
ALTER TABLE audit_events ADD CONSTRAINT chk_audit_event_type CHECK (event_type ~ '^[A-Z_]{2,100}$');
CREATE INDEX idx_audit_actor_created ON audit_events (actor, created_at DESC);
CREATE INDEX idx_audit_type_created ON audit_events (event_type, created_at DESC);

UPDATE system_metrics SET recorded_at = NOW() WHERE recorded_at IS NULL;
ALTER TABLE system_metrics ALTER COLUMN recorded_at SET NOT NULL;
