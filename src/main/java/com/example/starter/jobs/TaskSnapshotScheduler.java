package com.example.starter.jobs;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.jobs.enabled", havingValue = "true")
@RequiredArgsConstructor
class TaskSnapshotScheduler {
    private final TaskSnapshotService snapshots;

    @Scheduled(fixedDelayString = "${app.jobs.task-snapshot.delay-ms:60000}",
            initialDelayString = "${app.jobs.task-snapshot.initial-delay-ms:10000}")
    public void poll() {
        snapshots.capture();
    }
}
