-- Rooms get a stable URL slug and metadata
ALTER TABLE chat_rooms ADD COLUMN slug VARCHAR(50);
UPDATE chat_rooms SET slug = lower(name) WHERE slug IS NULL;
ALTER TABLE chat_rooms ALTER COLUMN slug SET NOT NULL;
ALTER TABLE chat_rooms ADD CONSTRAINT uq_chat_rooms_slug UNIQUE (slug);
ALTER TABLE chat_rooms ADD CONSTRAINT chk_chat_rooms_slug CHECK (slug ~ '^[a-z0-9-]{2,50}$');
ALTER TABLE chat_rooms ADD COLUMN description VARCHAR(255);
ALTER TABLE chat_rooms ADD COLUMN created_by VARCHAR(100) NOT NULL DEFAULT 'system';
ALTER TABLE chat_rooms ALTER COLUMN created_at SET NOT NULL;

-- Messages: room messages, private messages and announcements share one table
ALTER TABLE chat_messages ADD COLUMN recipient VARCHAR(100);
ALTER TABLE chat_messages ALTER COLUMN created_at SET NOT NULL;
ALTER TABLE chat_messages DROP CONSTRAINT IF EXISTS chat_messages_room_id_fkey;
ALTER TABLE chat_messages ADD CONSTRAINT fk_chat_messages_room
    FOREIGN KEY (room_id) REFERENCES chat_rooms(id) ON DELETE CASCADE;
ALTER TABLE chat_messages ADD CONSTRAINT chk_chat_messages_type
    CHECK (type IN ('TEXT', 'PRIVATE', 'ANNOUNCEMENT'));
ALTER TABLE chat_messages ADD CONSTRAINT chk_chat_messages_target CHECK (
       (type = 'TEXT'         AND room_id IS NOT NULL AND recipient IS NULL)
    OR (type = 'PRIVATE'      AND room_id IS NULL     AND recipient IS NOT NULL)
    OR (type = 'ANNOUNCEMENT' AND room_id IS NULL     AND recipient IS NULL));
ALTER TABLE chat_messages ADD CONSTRAINT chk_chat_messages_length CHECK (char_length(content) BETWEEN 1 AND 2000);

CREATE INDEX idx_messages_private ON chat_messages (sender, recipient, created_at DESC) WHERE type = 'PRIVATE';
CREATE INDEX idx_messages_announcements ON chat_messages (created_at DESC) WHERE type = 'ANNOUNCEMENT';

UPDATE chat_rooms SET description = 'Company-wide chat'      WHERE slug = 'general';
UPDATE chat_rooms SET description = 'Engineering discussion' WHERE slug = 'engineering';
UPDATE chat_rooms SET description = 'Anything goes'          WHERE slug = 'random';
