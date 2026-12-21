-- The V1 demo endpoints point at hosts that do not exist and would only fill the DLQ.
DELETE FROM webhook_endpoints WHERE url IN ('http://order-service/webhooks', 'http://notify-service/webhooks');

-- Endpoints
ALTER TABLE webhook_endpoints ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE webhook_endpoints ALTER COLUMN created_at SET NOT NULL;
ALTER TABLE webhook_endpoints ALTER COLUMN updated_at SET NOT NULL;
ALTER TABLE webhook_endpoints ADD CONSTRAINT chk_endpoint_url CHECK (url ~ '^https?://' AND char_length(url) <= 2048);
ALTER TABLE webhook_endpoints ADD CONSTRAINT chk_endpoint_events CHECK (cardinality(events) > 0);
CREATE INDEX idx_endpoints_events ON webhook_endpoints USING GIN (events) WHERE active;

-- Deliveries: one row per (event, endpoint); claimed by workers with a lease
ALTER TABLE webhook_deliveries ADD COLUMN event_id UUID;
UPDATE webhook_deliveries SET event_id = id WHERE event_id IS NULL;
ALTER TABLE webhook_deliveries ALTER COLUMN event_id SET NOT NULL;
ALTER TABLE webhook_deliveries ADD COLUMN locked_until TIMESTAMP WITH TIME ZONE;
ALTER TABLE webhook_deliveries ADD COLUMN duration_ms BIGINT;
ALTER TABLE webhook_deliveries ALTER COLUMN created_at SET NOT NULL;
UPDATE webhook_deliveries SET next_retry_at = created_at WHERE next_retry_at IS NULL;
ALTER TABLE webhook_deliveries ADD CONSTRAINT chk_delivery_status
    CHECK (status IN ('PENDING', 'IN_PROGRESS', 'SUCCEEDED', 'DEAD'));
ALTER TABLE webhook_deliveries DROP CONSTRAINT IF EXISTS webhook_deliveries_endpoint_id_fkey;
ALTER TABLE webhook_deliveries ADD CONSTRAINT fk_delivery_endpoint
    FOREIGN KEY (endpoint_id) REFERENCES webhook_endpoints(id) ON DELETE CASCADE;
-- not unique: a redelivery is a new row for the same event id, so receivers can de-duplicate on X-Webhook-Event-Id
CREATE INDEX idx_deliveries_event ON webhook_deliveries (event_id);
DROP INDEX IF EXISTS idx_deliveries_status;
CREATE INDEX idx_deliveries_due ON webhook_deliveries (next_retry_at) WHERE status = 'PENDING';
CREATE INDEX idx_deliveries_lease ON webhook_deliveries (locked_until) WHERE status = 'IN_PROGRESS';

-- Dead letters follow their endpoint/delivery
ALTER TABLE webhook_dlq DROP CONSTRAINT IF EXISTS webhook_dlq_delivery_id_fkey;
ALTER TABLE webhook_dlq DROP CONSTRAINT IF EXISTS webhook_dlq_endpoint_id_fkey;
ALTER TABLE webhook_dlq ADD CONSTRAINT fk_dlq_delivery FOREIGN KEY (delivery_id) REFERENCES webhook_deliveries(id) ON DELETE CASCADE;
ALTER TABLE webhook_dlq ADD CONSTRAINT fk_dlq_endpoint FOREIGN KEY (endpoint_id) REFERENCES webhook_endpoints(id) ON DELETE CASCADE;
ALTER TABLE webhook_dlq ADD CONSTRAINT uq_dlq_delivery UNIQUE (delivery_id);
ALTER TABLE webhook_dlq ALTER COLUMN failed_at SET NOT NULL;

-- Incoming events: provider id for idempotency, processing outcome
ALTER TABLE incoming_webhook_events ADD COLUMN external_id VARCHAR(255);
UPDATE incoming_webhook_events SET external_id = id::text WHERE external_id IS NULL;
ALTER TABLE incoming_webhook_events ALTER COLUMN external_id SET NOT NULL;
ALTER TABLE incoming_webhook_events ADD COLUMN error TEXT;
ALTER TABLE incoming_webhook_events ADD COLUMN attempts INTEGER NOT NULL DEFAULT 0;
ALTER TABLE incoming_webhook_events ALTER COLUMN received_at SET NOT NULL;
ALTER TABLE incoming_webhook_events ADD CONSTRAINT uq_incoming_source_external UNIQUE (source, external_id);
CREATE INDEX idx_incoming_unprocessed ON incoming_webhook_events (received_at) WHERE NOT processed;
