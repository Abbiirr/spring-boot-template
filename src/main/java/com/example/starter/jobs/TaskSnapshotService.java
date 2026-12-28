package com.example.starter.jobs;

import com.example.starter.task.TaskLookup;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;

@Service
class TaskSnapshotService {
    static final int SAMPLE_LIMIT = 1_000;

    private final TaskDailySnapshotRepository snapshots;
    private final TaskLookup tasks;
    private final Clock clock;
    private final TransactionTemplate transaction;

    TaskSnapshotService(TaskDailySnapshotRepository snapshots, TaskLookup tasks, Clock clock,
                        PlatformTransactionManager manager) {
        this.snapshots = snapshots;
        this.tasks = tasks;
        this.clock = clock;
        this.transaction = new TransactionTemplate(manager);
        this.transaction.setTimeout(10);
    }

    /** Returns true only when this call creates the UTC day's snapshot. */
    public boolean capture() {
        LocalDate day = LocalDate.now(clock);
        try {
            return Boolean.TRUE.equals(transaction.execute(status -> insertIfMissing(day)));
        } catch (DataIntegrityViolationException conflict) {
            // The primary key picks one winner when replicas capture the same day concurrently.
            if (snapshots.existsById(day)) return false;
            throw conflict;
        }
    }

    private boolean insertIfMissing(LocalDate day) {
        if (snapshots.existsById(day)) return false;
        snapshots.saveAndFlush(new TaskDailySnapshot(day, tasks.countNewest(SAMPLE_LIMIT), clock.instant()));
        return true;
    }
}
