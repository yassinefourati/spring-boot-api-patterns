CREATE TABLE file_metadata (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    original_filename VARCHAR(500) NOT NULL,
    stored_filename VARCHAR(500) NOT NULL,
    content_type VARCHAR(255) NOT NULL,
    size_bytes BIGINT NOT NULL,
    storage_provider VARCHAR(50) NOT NULL,
    storage_path TEXT NOT NULL,
    checksum_sha256 VARCHAR(64),
    version INTEGER NOT NULL DEFAULT 1,
    parent_id UUID REFERENCES file_metadata(id),
    uploaded_by VARCHAR(255),
    tags TEXT[] DEFAULT '{}',
    metadata JSONB DEFAULT '{}',
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE DEFAULT NOW()
);

CREATE TABLE file_access_log (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    file_id UUID NOT NULL REFERENCES file_metadata(id),
    action VARCHAR(50) NOT NULL,
    actor VARCHAR(255),
    ip_address VARCHAR(50),
    user_agent TEXT,
    accessed_at TIMESTAMP WITH TIME ZONE DEFAULT NOW()
);

CREATE INDEX idx_file_metadata_parent ON file_metadata(parent_id);
CREATE INDEX idx_file_metadata_uploader ON file_metadata(uploaded_by, created_at DESC);
CREATE INDEX idx_file_access_log_file ON file_access_log(file_id, accessed_at DESC);
