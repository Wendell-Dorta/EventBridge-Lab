ALTER TABLE outbox_events
    ADD COLUMN IF NOT EXISTS next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT NOW();

CREATE INDEX IF NOT EXISTS ix_orders_created_at
    ON orders (created_at DESC);

CREATE INDEX IF NOT EXISTS ix_orders_customer_created
    ON orders (customer_id, created_at DESC);

CREATE INDEX IF NOT EXISTS ix_orders_status_created
    ON orders (status, created_at DESC);

CREATE INDEX IF NOT EXISTS ix_outbox_status_next_attempt
    ON outbox_events (status, next_attempt_at, created_at);

CREATE INDEX IF NOT EXISTS ix_refresh_tokens_expires_at
    ON refresh_tokens (expires_at);

CREATE INDEX IF NOT EXISTS ix_refresh_tokens_user_revoked
    ON refresh_tokens (username, revoked);

CREATE INDEX IF NOT EXISTS ix_users_created_at
    ON users (created_at ASC);
