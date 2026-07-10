CREATE TABLE orders (
    id             UUID PRIMARY KEY,
    customer_id    UUID NOT NULL,
    status         VARCHAR(20) NOT NULL
        CHECK (status IN ('PENDING', 'PROCESSING', 'SHIPPED', 'DELIVERED', 'CANCELLED')),
    total_amount   NUMERIC(12, 2) NOT NULL CHECK (total_amount >= 0),
    created_at     TIMESTAMPTZ NOT NULL,
    updated_at     TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_orders_status_created ON orders (status, created_at);

CREATE TABLE order_items (
    id             UUID PRIMARY KEY,
    order_id       UUID NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
    product_id     UUID NOT NULL,
    product_name   VARCHAR(255) NOT NULL,
    quantity       INTEGER NOT NULL CHECK (quantity > 0),
    unit_price     NUMERIC(12, 2) NOT NULL CHECK (unit_price > 0)
);

CREATE INDEX idx_order_items_order_id ON order_items (order_id);
