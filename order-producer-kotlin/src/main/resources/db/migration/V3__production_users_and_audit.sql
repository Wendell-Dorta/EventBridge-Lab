CREATE TABLE IF NOT EXISTS users (
    id                    UUID         PRIMARY KEY,
    username              VARCHAR(60)  NOT NULL,
    email                 VARCHAR(120) NOT NULL,
    password_hash         VARCHAR(120) NOT NULL,
    roles                 VARCHAR(120) NOT NULL,
    customer_scope        VARCHAR(100) NOT NULL,
    active                BOOLEAN      NOT NULL DEFAULT TRUE,
    failed_login_attempts INTEGER      NOT NULL DEFAULT 0,
    locked_until          TIMESTAMPTZ  NULL,
    lgpd_consent_at       TIMESTAMPTZ  NOT NULL,
    created_at            TIMESTAMPTZ  NOT NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_users_username
    ON users (username);

CREATE UNIQUE INDEX IF NOT EXISTS ux_users_email
    ON users (email);

CREATE TABLE IF NOT EXISTS security_audit_logs (
    id         UUID         PRIMARY KEY,
    event_type VARCHAR(60)  NOT NULL,
    actor      VARCHAR(60)  NOT NULL,
    target     VARCHAR(120) NOT NULL,
    ip_address VARCHAR(60)  NOT NULL,
    details    TEXT         NULL,
    created_at TIMESTAMPTZ  NOT NULL
);

CREATE INDEX IF NOT EXISTS ix_security_audit_logs_created_at
    ON security_audit_logs (created_at DESC);
