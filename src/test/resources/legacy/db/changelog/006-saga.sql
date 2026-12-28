--liquibase formatted sql

--changeset starter:006-saga
CREATE TABLE saga_inventory (
    sku VARCHAR(120) PRIMARY KEY,
    available INTEGER NOT NULL CHECK (available >= 0)
);
CREATE TABLE saga_credit (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    balance_cents BIGINT NOT NULL CHECK (balance_cents >= 0)
);
CREATE TABLE saga_orders (
    id UUID PRIMARY KEY,
    request_id UUID NOT NULL UNIQUE,
    sku VARCHAR(120) NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    status VARCHAR(24) NOT NULL CHECK (status IN ('PROCESSING','COMPLETED','CANCELLING','CANCELLED','FAILED','MANUAL_REVIEW')),
    step VARCHAR(16) NOT NULL CHECK (step IN ('RESERVE','CHARGE','FINISH','REFUND','RELEASE','DONE')),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    last_error VARCHAR(240),
    failure_reason VARCHAR(240),
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX saga_orders_due ON saga_orders(next_attempt_at, created_at)
    WHERE status IN ('PROCESSING','CANCELLING');
CREATE TABLE saga_reservations (
    order_id UUID PRIMARY KEY REFERENCES saga_orders(id),
    sku VARCHAR(120) NOT NULL REFERENCES saga_inventory(sku),
    quantity INTEGER NOT NULL CHECK (quantity > 0)
);
CREATE TABLE saga_ledger (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES saga_orders(id),
    entry_type VARCHAR(8) NOT NULL CHECK (entry_type IN ('CHARGE','REFUND')),
    amount_cents BIGINT NOT NULL CHECK (amount_cents > 0),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (order_id, entry_type)
);
--rollback DROP TABLE saga_ledger;
--rollback DROP TABLE saga_reservations;
--rollback DROP TABLE saga_orders;
--rollback DROP TABLE saga_credit;
--rollback DROP TABLE saga_inventory;
