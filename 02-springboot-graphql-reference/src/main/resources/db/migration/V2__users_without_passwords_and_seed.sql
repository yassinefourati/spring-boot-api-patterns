-- Authentication is handled by the JWT layer (app.security.users); the users table is
-- the GraphQL-visible account directory, so it no longer stores password hashes.
ALTER TABLE users DROP COLUMN password_hash;
ALTER TABLE products ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE orders   ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE order_items DROP CONSTRAINT order_items_order_id_fkey,
    ADD CONSTRAINT order_items_order_id_fkey FOREIGN KEY (order_id) REFERENCES orders(id) ON DELETE CASCADE;
ALTER TABLE products ADD CONSTRAINT products_stock_non_negative CHECK (stock >= 0);
ALTER TABLE products ADD CONSTRAINT products_price_non_negative CHECK (price >= 0);

CREATE INDEX idx_orders_customer ON orders (customer_id, created_at DESC);
CREATE INDEX idx_orders_status   ON orders (status);
CREATE INDEX idx_items_order     ON order_items (order_id);
CREATE INDEX idx_products_category ON products (category);

INSERT INTO users (username, email, role) VALUES
    ('admin', 'admin@reference.com', 'ADMIN'),
    ('alice', 'alice@reference.com', 'USER'),
    ('bob',   'bob@reference.com',   'USER');

INSERT INTO products (name, description, price, stock, category) VALUES
    ('4K Monitor 27"', 'IPS, 144Hz', 599.00, 75, 'Electronics'),
    ('Ergonomic Mouse', 'Wireless, 90-day battery', 79.99, 300, 'Peripherals');
