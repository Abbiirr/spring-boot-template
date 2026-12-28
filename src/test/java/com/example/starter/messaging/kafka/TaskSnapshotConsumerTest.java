package com.example.starter.messaging.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TaskSnapshotConsumerTest {
    private final SnapshotAuditRepository audits = mock(SnapshotAuditRepository.class);
    private final TaskSnapshotConsumer consumer =
            new TaskSnapshotConsumer(new ObjectMapper(), audits, Clock.systemUTC());
    private final UUID id = UUID.randomUUID();

    private String payload(long taskId) {
        return "{\"eventId\":\"" + id + "\",\"taskId\":" + taskId + ",\"title\":\"Review\"}";
    }

    @Test
    void insertsWithoutReadingFirst() {
        consumer.consume(payload(1));
        verify(audits).saveAndFlush(argThat(audit -> audit.event().equals(new TaskSnapshotEvent(id, 1, "Review"))));
        verify(audits, never()).findById(any());
    }

    @Test
    void acceptsMatchingRedeliveryAndRejectsConflictingReuse() {
        when(audits.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate"));
        when(audits.findById(id)).thenReturn(Optional.of(
                new SnapshotAudit(new TaskSnapshotEvent(id, 1, "Review"), Instant.now())));
        consumer.consume(payload(1));
        assertThrows(IllegalArgumentException.class, () -> consumer.consume(payload(2)));
    }

    @Test
    void unrelatedConstraintFailuresAreNotMistakenForDuplicates() {
        when(audits.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("other"));
        when(audits.findById(id)).thenReturn(Optional.empty());
        assertThrows(DataIntegrityViolationException.class, () -> consumer.consume(payload(1)));
    }

    @Test
    void rejectsMalformedAndInvalidEventsBeforeWriting() {
        assertThrows(IllegalArgumentException.class, () -> consumer.consume("{"));
        assertThrows(IllegalArgumentException.class, () -> consumer.consume(payload(0)));
        verifyNoInteractions(audits);
    }
}
