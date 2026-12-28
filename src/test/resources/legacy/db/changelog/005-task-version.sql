--liquibase formatted sql

--changeset starter:005-task-version
ALTER TABLE tasks ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
