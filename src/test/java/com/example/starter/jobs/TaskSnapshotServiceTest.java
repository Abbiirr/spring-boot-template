package com.example.starter.jobs;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class TaskSnapshotServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final TaskSnapshotService service = new TaskSnapshotService(jdbc);

    @Test
    void skipsWhenAnotherTransactionOwnsTheLock() {
        when(jdbc.queryForObject(anyString(), eq(Boolean.class))).thenReturn(false);
        assertThat(service.capture()).isFalse();
        verify(jdbc, never()).update(anyString());
    }

    @Test
    void reportsWhetherTheSnapshotWasInserted() {
        when(jdbc.queryForObject(anyString(), eq(Boolean.class))).thenReturn(true);
        when(jdbc.update(anyString())).thenReturn(1, 0);
        assertThat(service.capture()).isTrue();
        assertThat(service.capture()).isFalse();
    }

    @Test
    void propagatesDatabaseFailuresForTheNextPollToRetry() {
        when(jdbc.queryForObject(anyString(), eq(Boolean.class))).thenReturn(true);
        when(jdbc.update(anyString())).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("unavailable"));
        org.assertj.core.api.Assertions.assertThatThrownBy(service::capture)
                .isInstanceOf(org.springframework.dao.DataAccessResourceFailureException.class);
    }
}
