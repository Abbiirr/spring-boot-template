--liquibase formatted sql

--changeset starter:007
CREATE TABLE task_snapshot_outbox (
    event_id UUID PRIMARY KEY,
    task_id BIGINT NOT NULL,
    title VARCHAR(120) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempts INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    claim_token UUID,
    lease_until TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    sent_at TIMESTAMPTZ,
    CONSTRAINT task_snapshot_outbox_status CHECK (status IN ('PENDING', 'SENDING', 'SENT', 'DEAD')),
    CONSTRAINT task_snapshot_outbox_attempts CHECK (attempts >= 0)
);
CREATE INDEX task_snapshot_outbox_due ON task_snapshot_outbox (next_attempt_at)
    WHERE status = 'PENDING';
CREATE INDEX task_snapshot_outbox_leases ON task_snapshot_outbox (lease_until)
    WHERE status = 'SENDING';
--rollback DROP TABLE task_snapshot_outbox;
