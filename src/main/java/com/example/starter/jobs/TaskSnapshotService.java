package com.example.starter.jobs;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class TaskSnapshotService {
    // Reserve this two-integer advisory lock key for the task snapshot job.
    private static final String LOCK_SQL = "SELECT pg_try_advisory_xact_lock(714205, 1)";
    private static final String INSERT_SQL = """
            INSERT INTO task_daily_snapshots (snapshot_day, sampled_task_count, captured_at)
            SELECT (CURRENT_TIMESTAMP AT TIME ZONE 'UTC')::date, count(*), CURRENT_TIMESTAMP
            FROM (SELECT id FROM tasks ORDER BY id DESC LIMIT 1000) recent
            ON CONFLICT (snapshot_day) DO NOTHING
            """;

    private final JdbcTemplate jdbc;

    TaskSnapshotService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Returns true only when this transaction creates the day's snapshot. */
    @Transactional(timeout = 10)
    public boolean capture() {
        if (!Boolean.TRUE.equals(jdbc.queryForObject(LOCK_SQL, Boolean.class))) {
            return false;
        }
        return jdbc.update(INSERT_SQL) == 1;
    }
}
