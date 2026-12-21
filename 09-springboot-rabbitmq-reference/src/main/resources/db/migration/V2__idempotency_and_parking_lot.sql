ALTER TABLE message_log ADD COLUMN message_id VARCHAR(255);
ALTER TABLE message_log ADD COLUMN attempt INTEGER NOT NULL DEFAULT 1;
UPDATE message_log SET received_at = NOW() WHERE received_at IS NULL;
ALTER TABLE message_log ALTER COLUMN received_at SET NOT NULL;
UPDATE message_log SET status = 'PROCESSED' WHERE status NOT IN ('PROCESSED', 'DUPLICATE', 'RETRYING', 'PARKED');
ALTER TABLE message_log ADD CONSTRAINT chk_message_log_status CHECK (status IN ('PROCESSED', 'DUPLICATE', 'RETRYING', 'PARKED'));
CREATE INDEX idx_message_log_queue ON message_log (queue_name, received_at DESC);
CREATE INDEX idx_message_log_message ON message_log (message_id);

-- Consumer idempotency: one row per (queue, message id)
CREATE TABLE processed_messages (
    queue_name   VARCHAR(255) NOT NULL,
    message_id   VARCHAR(255) NOT NULL,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (queue_name, message_id)
);

-- Messages that could not be processed (permanent error or retries exhausted)
CREATE TABLE parked_messages (
    id                    UUID PRIMARY KEY,
    message_id            VARCHAR(255),
    original_exchange     VARCHAR(255) NOT NULL,
    original_routing_key  VARCHAR(255) NOT NULL,
    original_queue        VARCHAR(255),
    payload               TEXT NOT NULL,
    content_type          VARCHAR(100),
    reason                TEXT,
    attempts              INTEGER NOT NULL,
    status                VARCHAR(20) NOT NULL CHECK (status IN ('NEW', 'REPLAYED', 'DISCARDED')),
    received_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    resolved_at           TIMESTAMP WITH TIME ZONE
);
CREATE INDEX idx_parked_status ON parked_messages (status, received_at DESC);
