--liquibase formatted sql

--changeset payment:000001
CREATE TABLE payments (
    payment_id UUID PRIMARY KEY,
    saga_id UUID NOT NULL UNIQUE,
    correlation_id UUID NOT NULL,
    order_id UUID NOT NULL,
    buyer_id UUID,
    buyer_email VARCHAR(2048),
    amount NUMERIC(19,2) CHECK (amount > 0),
    payment_code VARCHAR(100),
    payment_url TEXT,
    status VARCHAR(20) NOT NULL CHECK (status IN ('NO_CHARGE','PENDING','APPROVED','DECLINED','VOIDED','REFUNDED')),
    creation_version BIGINT CHECK (creation_version > 0),
    cancel_version BIGINT NOT NULL DEFAULT 0 CHECK (cancel_version >= 0),
    expires_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    approved_at TIMESTAMPTZ,
    refunded_at TIMESTAMPTZ,
    CHECK ((status = 'NO_CHARGE') = (creation_version IS NULL)),
    CHECK (creation_version IS NULL OR
           (buyer_id IS NOT NULL AND buyer_email IS NOT NULL AND amount IS NOT NULL AND payment_code IS NOT NULL
            AND payment_url IS NOT NULL AND expires_at IS NOT NULL)),
    CHECK ((status IN ('APPROVED','REFUNDED')) = (approved_at IS NOT NULL)),
    CHECK ((status = 'REFUNDED') = (refunded_at IS NOT NULL))
);
