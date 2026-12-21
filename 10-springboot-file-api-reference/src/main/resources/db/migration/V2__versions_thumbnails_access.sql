-- A "file" is its first row (parent_id NULL); each new version is a row pointing at it.
UPDATE file_metadata SET created_at = NOW() WHERE created_at IS NULL;
UPDATE file_metadata SET updated_at = created_at WHERE updated_at IS NULL;
ALTER TABLE file_metadata ALTER COLUMN created_at SET NOT NULL;
ALTER TABLE file_metadata ALTER COLUMN updated_at SET NOT NULL;
UPDATE file_metadata SET uploaded_by = 'unknown' WHERE uploaded_by IS NULL;
ALTER TABLE file_metadata ALTER COLUMN uploaded_by SET NOT NULL;
UPDATE file_metadata SET tags = '{}' WHERE tags IS NULL;
ALTER TABLE file_metadata ALTER COLUMN tags SET NOT NULL;
UPDATE file_metadata SET metadata = '{}' WHERE metadata IS NULL;
ALTER TABLE file_metadata ALTER COLUMN metadata SET NOT NULL;
UPDATE file_metadata SET checksum_sha256 = repeat('0', 64) WHERE checksum_sha256 IS NULL;
ALTER TABLE file_metadata ALTER COLUMN checksum_sha256 SET NOT NULL;
ALTER TABLE file_metadata ADD COLUMN thumbnail_path TEXT;
ALTER TABLE file_metadata ADD CONSTRAINT chk_file_size CHECK (size_bytes >= 0);
ALTER TABLE file_metadata ADD CONSTRAINT chk_file_version CHECK (version >= 1);
ALTER TABLE file_metadata ADD CONSTRAINT chk_file_provider CHECK (storage_provider IN ('MINIO', 'S3', 'AZURE', 'LOCAL'));
ALTER TABLE file_metadata DROP CONSTRAINT IF EXISTS file_metadata_parent_id_fkey;
ALTER TABLE file_metadata ADD CONSTRAINT fk_file_parent FOREIGN KEY (parent_id) REFERENCES file_metadata(id) ON DELETE CASCADE;
CREATE UNIQUE INDEX uq_file_version ON file_metadata (COALESCE(parent_id, id), version);
CREATE INDEX idx_file_tags ON file_metadata USING GIN (tags);

-- Pending direct-to-storage uploads (presigned PUT), completed by POST /api/files/uploads/{id}/complete
CREATE TABLE pending_uploads (
    id                UUID PRIMARY KEY,
    storage_path      TEXT NOT NULL,
    original_filename VARCHAR(255) NOT NULL,
    declared_type     VARCHAR(255),
    declared_size     BIGINT NOT NULL CHECK (declared_size > 0),
    parent_id         UUID REFERENCES file_metadata(id) ON DELETE CASCADE,
    requested_by      VARCHAR(255) NOT NULL,
    tags              TEXT[] NOT NULL DEFAULT '{}',
    expires_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_pending_expiry ON pending_uploads (expires_at);

-- Access log follows its file
ALTER TABLE file_access_log DROP CONSTRAINT IF EXISTS file_access_log_file_id_fkey;
ALTER TABLE file_access_log ADD CONSTRAINT fk_access_file FOREIGN KEY (file_id) REFERENCES file_metadata(id) ON DELETE CASCADE;
UPDATE file_access_log SET accessed_at = NOW() WHERE accessed_at IS NULL;
ALTER TABLE file_access_log ALTER COLUMN accessed_at SET NOT NULL;
