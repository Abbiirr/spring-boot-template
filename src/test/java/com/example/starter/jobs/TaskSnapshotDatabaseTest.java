package com.example.starter.jobs;

import com.example.starter.Concurrently;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {"app.auth.enabled=false", "app.jobs.enabled=false"})
@ActiveProfiles("test")
class TaskSnapshotDatabaseTest {
    @Autowired TaskSnapshotService service;
    @Autowired TaskDailySnapshotRepository snapshots;

    @BeforeEach
    void clean() {
        snapshots.deleteAll();
        assertThat(snapshots.count()).isZero();
    }

    @Test
    void capturesOnlyOncePerUtcDay() {
        assertThat(service.capture()).isTrue();
        assertThat(service.capture()).isFalse();
        List<TaskDailySnapshot> stored = snapshots.findAll();
        assertThat(stored).hasSize(1);
        assertThat(stored.getFirst().getId()).isEqualTo(LocalDate.now(ZoneOffset.UTC));
        assertThat(stored.getFirst().sampledTaskCount()).isBetween(0, 1000);
    }

    @Test
    void competingReplicasCreateExactlyOneSnapshot() throws Exception {
        Callable<Boolean> capture = service::capture;
        List<Boolean> results = Concurrently.run(Collections.nCopies(6, capture));
        assertThat(results).containsOnlyOnce(true);
        assertThat(snapshots.count()).isEqualTo(1);
    }
}
