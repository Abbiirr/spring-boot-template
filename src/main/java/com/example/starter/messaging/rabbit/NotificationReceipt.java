package com.example.starter.messaging.rabbit;

import com.example.starter.common.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "task_notification_receipts")
class NotificationReceipt extends AssignedIdEntity<UUID> {
    @Id
    private UUID eventId;

    @Column(nullable = false)
    private long taskId;

    @Column(nullable = false)
    private Instant receivedAt;

    protected NotificationReceipt() {}

    NotificationReceipt(TaskNotification event, Instant receivedAt) {
        this.eventId = event.eventId();
        this.taskId = event.taskId();
        this.receivedAt = receivedAt;
    }

    @Override
    public UUID getId() {
        return eventId;
    }

    TaskNotification event() {
        return new TaskNotification(eventId, taskId);
    }
}
