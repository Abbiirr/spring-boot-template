package com.example.starter.jobs;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {"app.auth.enabled=false", "app.jobs.enabled=false"})
@ActiveProfiles("test")
class TaskSnapshotDatabaseTest {
    @Autowired TaskSnapshotService snapshots;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;

    @Test
    @Transactional
    void capturesOnlyOncePerUtcDay() {
        jdbc.update("DELETE FROM task_daily_snapshots WHERE snapshot_day = (CURRENT_TIMESTAMP AT TIME ZONE 'UTC')::date");
        assertThat(snapshots.capture()).isTrue();
        assertThat(snapshots.capture()).isFalse();
        Integer count = jdbc.queryForObject("""
                SELECT sampled_task_count FROM task_daily_snapshots
                WHERE snapshot_day = (CURRENT_TIMESTAMP AT TIME ZONE 'UTC')::date
                """, Integer.class);
        assertThat(count).isBetween(0, 1000);
    }

    @Test
    void skipsWhileAnotherConnectionHoldsTheLock() throws Exception {
        try (var connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                try (var statement = connection.createStatement()) {
                    statement.execute("SELECT pg_advisory_xact_lock(714205, 1)");
                }
                assertThat(snapshots.capture()).isFalse();
            } finally {
                connection.rollback();
            }
        }
    }
}
