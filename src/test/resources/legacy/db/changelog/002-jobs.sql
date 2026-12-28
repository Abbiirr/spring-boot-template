--liquibase formatted sql

--changeset starter:002
CREATE TABLE task_daily_snapshots (
    snapshot_day DATE PRIMARY KEY,
    sampled_task_count INTEGER NOT NULL CHECK (sampled_task_count BETWEEN 0 AND 1000),
    captured_at TIMESTAMP WITH TIME ZONE NOT NULL
);
--rollback DROP TABLE task_daily_snapshots;
