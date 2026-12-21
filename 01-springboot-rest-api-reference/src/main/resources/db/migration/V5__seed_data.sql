-- ============================================================
-- V5: Seed data — demo users, roles, products
-- All hashes BCrypt cost 10 (fast for dev; use 12+ in prod)
-- ============================================================

-- ── Roles ─────────────────────────────────────────────────────────────────
INSERT INTO roles (id, name, description)
SELECT 'a0eebc99-9c0b-4ef8-bb6d-6bb9bd380a11', 'ADMIN',    'Full system access'
WHERE NOT EXISTS (SELECT 1 FROM roles WHERE name = 'ADMIN');

INSERT INTO roles (id, name, description)
SELECT 'a0eebc99-9c0b-4ef8-bb6d-6bb9bd380a12', 'MANAGER',  'Manage products and orders'
WHERE NOT EXISTS (SELECT 1 FROM roles WHERE name = 'MANAGER');

INSERT INTO roles (id, name, description)
SELECT 'a0eebc99-9c0b-4ef8-bb6d-6bb9bd380a13', 'USER',     'Standard access'
WHERE NOT EXISTS (SELECT 1 FROM roles WHERE name = 'USER');

INSERT INTO roles (id, name, description)
SELECT 'a0eebc99-9c0b-4ef8-bb6d-6bb9bd380a14', 'READONLY', 'Read-only access'
WHERE NOT EXISTS (SELECT 1 FROM roles WHERE name = 'READONLY');

-- ── Users ─────────────────────────────────────────────────────────────────
-- admin / Admin@123!
INSERT INTO users (id, username, email, password_hash, first_name, last_name, is_active, is_verified)
SELECT
    'b1eebc99-9c0b-4ef8-bb6d-6bb9bd380b11',
    'admin', 'admin@reference.com',
    '$2a$10$0LYilfCW/AeOaqwFuNzHs.j15DyIPDLEuIDgiGbGVElPi2LOEMkZe',
    'System', 'Admin', true, true
WHERE NOT EXISTS (SELECT 1 FROM users WHERE username = 'admin');

-- alice / Alice@123!
INSERT INTO users (id, username, email, password_hash, first_name, last_name, is_active, is_verified)
SELECT
    'b1eebc99-9c0b-4ef8-bb6d-6bb9bd380b12',
    'alice', 'alice@reference.com',
    '$2a$10$PwgXAkmh6uR8mqpWS99hReYArcOcoKyAeBbudNmqT47uRXNPcEu8m',
    'Alice', 'Smith', true, true
WHERE NOT EXISTS (SELECT 1 FROM users WHERE username = 'alice');

-- bob / Bob@123!
INSERT INTO users (id, username, email, password_hash, first_name, last_name, is_active, is_verified)
SELECT
    'b1eebc99-9c0b-4ef8-bb6d-6bb9bd380b13',
    'bob', 'bob@reference.com',
    '$2a$10$0c/XQLNQ9AA17fWggxaylelkKT.Msqgk0gU56pUYGMgFUb8bb7hjK',
    'Bob', 'Jones', true, true
WHERE NOT EXISTS (SELECT 1 FROM users WHERE username = 'bob');

-- manager / Manager@123!
INSERT INTO users (id, username, email, password_hash, first_name, last_name, is_active, is_verified)
SELECT
    'b1eebc99-9c0b-4ef8-bb6d-6bb9bd380b14',
    'manager', 'manager@reference.com',
    '$2a$10$FU9M/gUWPnO3oJxO6q/wTOD/tjV9yYpt3M5.FfwdVvAL6XO4OxICq',
    'Carol', 'Manager', true, true
WHERE NOT EXISTS (SELECT 1 FROM users WHERE username = 'manager');

-- viewer / Admin@123!  (intentionally inactive — tests deactivation flow)
INSERT INTO users (id, username, email, password_hash, first_name, last_name, is_active, is_verified)
SELECT
    'b1eebc99-9c0b-4ef8-bb6d-6bb9bd380b15',
    'viewer', 'viewer@reference.com',
    '$2a$10$0LYilfCW/AeOaqwFuNzHs.j15DyIPDLEuIDgiGbGVElPi2LOEMkZe',
    'Dave', 'Viewer', false, false
WHERE NOT EXISTS (SELECT 1 FROM users WHERE username = 'viewer');

-- ── Role assignments ───────────────────────────────────────────────────────
INSERT INTO user_roles (user_id, role_id)
SELECT 'b1eebc99-9c0b-4ef8-bb6d-6bb9bd380b11', 'a0eebc99-9c0b-4ef8-bb6d-6bb9bd380a11'
WHERE NOT EXISTS (SELECT 1 FROM user_roles
    WHERE user_id = 'b1eebc99-9c0b-4ef8-bb6d-6bb9bd380b11'
      AND role_id  = 'a0eebc99-9c0b-4ef8-bb6d-6bb9bd380a11');

INSERT INTO user_roles (user_id, role_id)
SELECT 'b1eebc99-9c0b-4ef8-bb6d-6bb9bd380b12', 'a0eebc99-9c0b-4ef8-bb6d-6bb9bd380a13'
WHERE NOT EXISTS (SELECT 1 FROM user_roles
    WHERE user_id = 'b1eebc99-9c0b-4ef8-bb6d-6bb9bd380b12'
      AND role_id  = 'a0eebc99-9c0b-4ef8-bb6d-6bb9bd380a13');

INSERT INTO user_roles (user_id, role_id)
SELECT 'b1eebc99-9c0b-4ef8-bb6d-6bb9bd380b13', 'a0eebc99-9c0b-4ef8-bb6d-6bb9bd380a13'
WHERE NOT EXISTS (SELECT 1 FROM user_roles
    WHERE user_id = 'b1eebc99-9c0b-4ef8-bb6d-6bb9bd380b13'
      AND role_id  = 'a0eebc99-9c0b-4ef8-bb6d-6bb9bd380a13');

INSERT INTO user_roles (user_id, role_id)
SELECT 'b1eebc99-9c0b-4ef8-bb6d-6bb9bd380b14', 'a0eebc99-9c0b-4ef8-bb6d-6bb9bd380a12'
WHERE NOT EXISTS (SELECT 1 FROM user_roles
    WHERE user_id = 'b1eebc99-9c0b-4ef8-bb6d-6bb9bd380b14'
      AND role_id  = 'a0eebc99-9c0b-4ef8-bb6d-6bb9bd380a12');

INSERT INTO user_roles (user_id, role_id)
SELECT 'b1eebc99-9c0b-4ef8-bb6d-6bb9bd380b15', 'a0eebc99-9c0b-4ef8-bb6d-6bb9bd380a14'
WHERE NOT EXISTS (SELECT 1 FROM user_roles
    WHERE user_id = 'b1eebc99-9c0b-4ef8-bb6d-6bb9bd380b15'
      AND role_id  = 'a0eebc99-9c0b-4ef8-bb6d-6bb9bd380a14');

-- ── Sample products ────────────────────────────────────────────────────────
INSERT INTO products (sku, name, description, price, stock_quantity, category, is_active)
SELECT 'LAPTOP-001', 'ProBook Laptop 15"', 'Intel i7, 16GB RAM, 512GB SSD', 1299.99, 45, 'Electronics', true
WHERE NOT EXISTS (SELECT 1 FROM products WHERE sku = 'LAPTOP-001');

INSERT INTO products (sku, name, description, price, stock_quantity, category, is_active)
SELECT 'PHONE-001', 'SmartPhone X12', '6.7" AMOLED, 256GB, 5G', 899.00, 120, 'Electronics', true
WHERE NOT EXISTS (SELECT 1 FROM products WHERE sku = 'PHONE-001');

INSERT INTO products (sku, name, description, price, stock_quantity, category, is_active)
SELECT 'HEADSET-001', 'Noise-Cancelling Headset', 'ANC, 30hr battery, USB-C', 249.00, 200, 'Electronics', true
WHERE NOT EXISTS (SELECT 1 FROM products WHERE sku = 'HEADSET-001');

INSERT INTO products (sku, name, description, price, stock_quantity, category, is_active)
SELECT 'DESK-001', 'Ergonomic Standing Desk', 'Height-adjustable, motorised', 549.50, 30, 'Furniture', true
WHERE NOT EXISTS (SELECT 1 FROM products WHERE sku = 'DESK-001');

INSERT INTO products (sku, name, description, price, stock_quantity, category, is_active)
SELECT 'CHAIR-001', 'Mesh Office Chair', 'Lumbar support, adjustable arms', 349.99, 60, 'Furniture', true
WHERE NOT EXISTS (SELECT 1 FROM products WHERE sku = 'CHAIR-001');

INSERT INTO products (sku, name, description, price, stock_quantity, category, is_active)
SELECT 'MONITOR-001', '4K USB-C Monitor 27"', 'IPS panel, 144Hz, HDR400', 599.00, 75, 'Electronics', true
WHERE NOT EXISTS (SELECT 1 FROM products WHERE sku = 'MONITOR-001');

INSERT INTO products (sku, name, description, price, stock_quantity, category, is_active)
SELECT 'KEYBOARD-001', 'Mechanical Keyboard TKL', 'Cherry MX Brown, RGB backlit', 149.99, 180, 'Peripherals', true
WHERE NOT EXISTS (SELECT 1 FROM products WHERE sku = 'KEYBOARD-001');

INSERT INTO products (sku, name, description, price, stock_quantity, category, is_active)
SELECT 'MOUSE-001', 'Ergonomic Wireless Mouse', '2.4GHz + BT, 90-day battery', 79.99, 300, 'Peripherals', true
WHERE NOT EXISTS (SELECT 1 FROM products WHERE sku = 'MOUSE-001');

-- ── Seed data reference ────────────────────────────────────────────────────
-- Username   Password       Role      Notes
-- ─────────  ─────────────  ────────  ─────────────────────────────
-- admin      Admin@123!     ADMIN     Full access; used in tests
-- alice      Alice@123!     USER      Standard user; used in tests
-- bob        Bob@123!       USER      Standard user
-- manager    Manager@123!   MANAGER   Product management access
-- viewer     Admin@123!     READONLY  Inactive, e-mail unverified (login is refused)
