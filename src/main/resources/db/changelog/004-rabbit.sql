--liquibase formatted sql

--changeset starter:004
CREATE TABLE task_notification_receipts (
    event_id UUID PRIMARY KEY,
    task_id BIGINT NOT NULL,
    received_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
--rollback DROP TABLE task_notification_receipts;
