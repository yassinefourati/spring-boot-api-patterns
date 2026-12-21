CREATE TABLE message_log (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    exchange VARCHAR(255),
    routing_key VARCHAR(255),
    queue_name VARCHAR(255),
    message_type VARCHAR(100),
    payload JSONB NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'RECEIVED',
    error_message TEXT,
    received_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    processed_at TIMESTAMP WITH TIME ZONE
);
CREATE INDEX idx_message_log_type ON message_log(message_type, received_at DESC);
