CREATE TABLE products (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(255) NOT NULL,
    description TEXT,
    price NUMERIC(19,4) NOT NULL,
    stock INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW()
);
INSERT INTO products(name, description, price, stock) VALUES
  ('Alpha Widget','First widget',10.00,100),
  ('Beta Widget','Second widget',20.00,200),
  ('Gamma Widget','Third widget',30.00,300);
