package com.example.starter.jobs;

import com.example.starter.common.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "task_daily_snapshots")
class TaskDailySnapshot extends AssignedIdEntity<LocalDate> {
    @Id
    private LocalDate snapshotDay;

    @Column(nullable = false)
    private int sampledTaskCount;

    @Column(nullable = false)
    private Instant capturedAt;

    protected TaskDailySnapshot() {}

    TaskDailySnapshot(LocalDate snapshotDay, int sampledTaskCount, Instant capturedAt) {
        this.snapshotDay = snapshotDay;
        this.sampledTaskCount = sampledTaskCount;
        this.capturedAt = capturedAt;
    }

    @Override
    public LocalDate getId() {
        return snapshotDay;
    }

    int sampledTaskCount() {
        return sampledTaskCount;
    }
}
