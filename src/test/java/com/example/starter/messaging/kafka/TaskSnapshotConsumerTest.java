package com.example.starter.messaging.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TaskSnapshotConsumerTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final TaskSnapshotConsumer consumer = new TaskSnapshotConsumer(new ObjectMapper(), jdbc);
    private final UUID id = UUID.randomUUID();

    private String payload(long taskId) {
        return "{\"eventId\":\"" + id + "\",\"taskId\":" + taskId + ",\"title\":\"Review\"}";
    }

    @Test
    void insertsValidSnapshot() {
        when(jdbc.update(anyString(), eq(id), eq(1L), eq("Review"))).thenReturn(1);
        consumer.consume(payload(1));
        verify(jdbc).update(anyString(), eq(id), eq(1L), eq("Review"));
    }

    @Test
    void acceptsMatchingRedeliveryAndRejectsConflictingReuse() {
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(id), eq(1L), eq("Review")))
                .thenReturn(1, 0);
        consumer.consume(payload(1));
        assertThrows(IllegalArgumentException.class, () -> consumer.consume(payload(1)));
    }

    @Test
    void rejectsMalformedAndInvalidEventsBeforeWriting() {
        assertThrows(IllegalArgumentException.class, () -> consumer.consume("{"));
        assertThrows(IllegalArgumentException.class, () -> consumer.consume(payload(0)));
        verifyNoInteractions(jdbc);
    }
}
