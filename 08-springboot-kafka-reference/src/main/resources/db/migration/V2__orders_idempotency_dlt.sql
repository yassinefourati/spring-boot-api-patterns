-- Business table written in the same transaction as its outbox rows
CREATE TABLE orders (
    id           UUID PRIMARY KEY,
    customer_id  VARCHAR(100) NOT NULL,
    total_cents  BIGINT       NOT NULL CHECK (total_cents >= 0),
    currency     VARCHAR(3)     NOT NULL,
    status       VARCHAR(20)  NOT NULL CHECK (status IN ('CREATED', 'CONFIRMED', 'PAID', 'REJECTED')),
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    version      BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX idx_orders_customer ON orders (customer_id, created_at DESC);

-- Outbox: delivery bookkeeping
ALTER TABLE outbox_events ADD COLUMN message_key VARCHAR(255);
UPDATE outbox_events SET message_key = aggregate_id WHERE message_key IS NULL;
ALTER TABLE outbox_events ALTER COLUMN message_key SET NOT NULL;
ALTER TABLE outbox_events ADD COLUMN attempts INTEGER NOT NULL DEFAULT 0;
ALTER TABLE outbox_events ADD COLUMN last_error TEXT;
ALTER TABLE outbox_events ALTER COLUMN created_at SET NOT NULL;
ALTER TABLE outbox_events ALTER COLUMN event_version DROP DEFAULT;   -- 'v1' cannot be cast to integer
ALTER TABLE outbox_events ALTER COLUMN event_version TYPE INTEGER USING (regexp_replace(event_version, '\D', '', 'g'))::integer;
ALTER TABLE outbox_events ALTER COLUMN event_version SET DEFAULT 1;
ALTER TABLE outbox_events ADD CONSTRAINT chk_outbox_status CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED'));
DROP INDEX IF EXISTS idx_outbox_status;
CREATE INDEX idx_outbox_pending ON outbox_events (created_at) WHERE status = 'PENDING';

-- Consumer side: idempotency (each event handled once per consumer group)
CREATE TABLE processed_events (
    consumer_group VARCHAR(255) NOT NULL,
    event_id       UUID         NOT NULL,
    processed_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (consumer_group, event_id)
);

-- Consumer audit log
ALTER TABLE kafka_event_log ADD COLUMN event_id UUID;
ALTER TABLE kafka_event_log ADD COLUMN message_key VARCHAR(255);
ALTER TABLE kafka_event_log ALTER COLUMN event_version DROP DEFAULT;   -- 'v1' cannot be cast to integer
ALTER TABLE kafka_event_log ALTER COLUMN event_version TYPE INTEGER USING (regexp_replace(event_version, '\D', '', 'g'))::integer;
ALTER TABLE kafka_event_log ALTER COLUMN event_version SET DEFAULT 1;
ALTER TABLE kafka_event_log ALTER COLUMN received_at SET NOT NULL;
ALTER TABLE kafka_event_log ADD CONSTRAINT chk_event_log_status CHECK (status IN ('PROCESSED', 'DUPLICATE'));
CREATE INDEX idx_event_log_event ON kafka_event_log (event_id);

-- Records that exhausted retries (or were not retryable), captured from <topic>.DLT
CREATE TABLE dead_letter_events (
    id               UUID PRIMARY KEY,
    original_topic   VARCHAR(255) NOT NULL,
    dlt_topic        VARCHAR(255) NOT NULL,
    dlt_partition    INTEGER      NOT NULL,
    dlt_offset       BIGINT       NOT NULL,
    message_key      VARCHAR(255),
    payload          TEXT         NOT NULL,
    event_type       VARCHAR(100),
    exception_class  VARCHAR(500),
    exception_message TEXT,
    status           VARCHAR(20)  NOT NULL CHECK (status IN ('NEW', 'REPLAYED', 'DISCARDED')),
    received_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    resolved_at      TIMESTAMP WITH TIME ZONE,
    replay_count     INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT uq_dlt_position UNIQUE (dlt_topic, dlt_partition, dlt_offset)
);
CREATE INDEX idx_dlt_status ON dead_letter_events (status, received_at DESC);
