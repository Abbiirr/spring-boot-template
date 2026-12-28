package com.example.starter.messaging.kafka;

import com.example.starter.common.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "task_snapshot_audit")
class SnapshotAudit extends AssignedIdEntity<UUID> {
    @Id
    private UUID eventId;

    @Column(nullable = false)
    private long taskId;

    @Column(nullable = false, length = 120)
    private String title;

    @Column(nullable = false)
    private Instant receivedAt;

    protected SnapshotAudit() {}

    SnapshotAudit(TaskSnapshotEvent event, Instant receivedAt) {
        this.eventId = event.eventId();
        this.taskId = event.taskId();
        this.title = event.title();
        this.receivedAt = receivedAt;
    }

    @Override
    public UUID getId() {
        return eventId;
    }

    TaskSnapshotEvent event() {
        return new TaskSnapshotEvent(eventId, taskId, title);
    }
}
