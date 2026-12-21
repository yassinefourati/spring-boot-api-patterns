CREATE TABLE order_lines (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id   UUID NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    product_id UUID NOT NULL REFERENCES products(id),
    quantity   INTEGER NOT NULL CHECK (quantity > 0),
    unit_price NUMERIC(19,4) NOT NULL
);
CREATE INDEX idx_order_lines_order ON order_lines (order_id);
CREATE INDEX idx_orders_customer   ON orders (customer_id, created_at DESC);

ALTER TABLE products  ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE products  ADD CONSTRAINT products_stock_non_negative CHECK (stock >= 0);
ALTER TABLE orders    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE orders    ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE DEFAULT NOW();
