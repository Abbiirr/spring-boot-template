package com.example.starter.jobs;

import com.example.starter.task.TaskLookup;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TaskSnapshotServiceTest {
    private static final LocalDate DAY = LocalDate.of(2026, 3, 1);
    private final TaskDailySnapshotRepository snapshots = mock(TaskDailySnapshotRepository.class);
    private final TaskLookup tasks = mock(TaskLookup.class);
    // 23:59:59 UTC is already the next day in zones east of UTC. The snapshot day must follow UTC.
    private final TaskSnapshotService service = new TaskSnapshotService(snapshots, tasks,
            Clock.fixed(Instant.parse("2026-03-01T23:59:59Z"), ZoneOffset.UTC), mock(PlatformTransactionManager.class));

    @Test
    void skipsADayThatIsAlreadyCaptured() {
        when(snapshots.existsById(DAY)).thenReturn(true);
        assertThat(service.capture()).isFalse();
        verify(snapshots, never()).saveAndFlush(any());
    }

    @Test
    void losingTheRaceForTheDayIsNotAnError() {
        when(snapshots.existsById(DAY)).thenReturn(false, true);
        when(snapshots.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate day"));
        assertThat(service.capture()).isFalse();
    }

    @Test
    void otherFailuresPropagateForTheNextPollToRetry() {
        when(snapshots.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("other constraint"));
        assertThatThrownBy(service::capture).isInstanceOf(DataIntegrityViolationException.class);
        when(tasks.countNewest(TaskSnapshotService.SAMPLE_LIMIT))
                .thenThrow(new DataAccessResourceFailureException("unavailable"));
        assertThatThrownBy(service::capture).isInstanceOf(DataAccessResourceFailureException.class);
    }
}
