--liquibase formatted sql

--changeset payment:000002
CREATE TABLE payment_inbox (
    message_id UUID PRIMARY KEY,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE payment_webhook_events (
    event_id UUID PRIMARY KEY,
    fingerprint CHAR(64) NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE payment_outbox (
    message_id UUID PRIMARY KEY,
    destination VARCHAR(20) NOT NULL CHECK (destination IN ('ORCHESTRATOR','NOTIFICATION')),
    body TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at TIMESTAMPTZ
);
CREATE INDEX ix_payment_outbox_pending ON payment_outbox (created_at, message_id) WHERE published_at IS NULL;
