CREATE TABLE IF NOT EXISTS orders (
    id              UUID            PRIMARY KEY,
    customer_id     VARCHAR(100)    NOT NULL,
    amount          NUMERIC(15, 2)  NOT NULL,
    currency        VARCHAR(3)      NOT NULL,
    status          VARCHAR(30)     NOT NULL,
    idempotency_key VARCHAR(120)    NOT NULL,
    created_at      TIMESTAMPTZ     NOT NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_orders_idempotency_key
    ON orders (idempotency_key);

CREATE TABLE IF NOT EXISTS outbox_events (
    id              UUID            PRIMARY KEY,
    aggregate_id    UUID            NOT NULL,
    event_type      VARCHAR(100)    NOT NULL,
    payload         TEXT            NOT NULL,
    status          VARCHAR(30)     NOT NULL,
    retry_count     INTEGER         NOT NULL DEFAULT 0,
    last_error      TEXT            NULL,
    created_at      TIMESTAMPTZ     NOT NULL,
    published_at    TIMESTAMPTZ     NULL
);

CREATE INDEX IF NOT EXISTS ix_outbox_events_status_created_at
    ON outbox_events (status, created_at);
