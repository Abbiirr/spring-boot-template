--liquibase formatted sql

--changeset starter:003
CREATE TABLE task_snapshot_audit (
    event_id UUID PRIMARY KEY,
    task_id BIGINT NOT NULL,
    title VARCHAR(120) NOT NULL,
    received_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
--rollback DROP TABLE task_snapshot_audit;
