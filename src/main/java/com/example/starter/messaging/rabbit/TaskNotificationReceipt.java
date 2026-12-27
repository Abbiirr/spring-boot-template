package com.example.starter.messaging.rabbit;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
class TaskNotificationReceipt {
    private final JdbcTemplate jdbc;

    TaskNotificationReceipt(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public void record(TaskNotification event) {
        if (event == null || event.eventId() == null || event.taskId() == null || event.taskId() <= 0) {
            throw new IllegalArgumentException("Invalid notification");
        }
        // The receipt is the example's durable business effect. The primary key
        // makes redelivery safe even when two consumers race.
        jdbc.update("""
                INSERT INTO task_notification_receipts (event_id, task_id)
                VALUES (?, ?) ON CONFLICT (event_id) DO NOTHING
                """, event.eventId(), event.taskId());
    }

    boolean exists(UUID eventId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM task_notification_receipts WHERE event_id = ?)",
                Boolean.class, eventId));
    }
}
