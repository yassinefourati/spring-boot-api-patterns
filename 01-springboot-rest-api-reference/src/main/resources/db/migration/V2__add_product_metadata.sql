-- V2: backward-compatible schema evolution example.
-- Every change is additive (nullable columns / new indexes), so the previous
-- application version keeps working during a rolling deployment.
-- Note: CREATE INDEX CONCURRENTLY cannot run inside Flyway's transaction.
-- On very large production tables, run such indexes in a separate
-- non-transactional migration (Flyway: `-- flyway:executeInTransaction=false`).

ALTER TABLE products ADD COLUMN IF NOT EXISTS metadata   JSONB DEFAULT '{}'::jsonb;
ALTER TABLE products ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMP WITH TIME ZONE;

CREATE INDEX IF NOT EXISTS idx_products_active_category_price
    ON products (category, price) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_products_metadata ON products USING GIN (metadata);

UPDATE products SET tags = ARRAY[LOWER(category)]
 WHERE (tags IS NULL OR cardinality(tags) = 0) AND category IS NOT NULL;

-- Brute-force protection columns used by AuthService
ALTER TABLE users ADD COLUMN IF NOT EXISTS login_attempts INTEGER NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN IF NOT EXISTS locked_until   TIMESTAMP WITH TIME ZONE;
ALTER TABLE users ADD COLUMN IF NOT EXISTS last_login_ip  VARCHAR(50);
