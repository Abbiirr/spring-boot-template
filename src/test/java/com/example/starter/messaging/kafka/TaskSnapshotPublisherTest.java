package com.example.starter.messaging.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class TaskSnapshotPublisherTest {
    @Test
    @SuppressWarnings("unchecked")
    void missingTaskIsNotPublished() {
        var jdbc = mock(JdbcTemplate.class);
        var kafka = (KafkaTemplate<Object, Object>) mock(KafkaTemplate.class);
        when(jdbc.queryForList("SELECT title FROM tasks WHERE id = ?", String.class, 42L))
                .thenReturn(List.of());
        var publisher = new TaskSnapshotPublisher(jdbc, kafka, new ObjectMapper());
        assertThrows(ResponseStatusException.class, () -> publisher.publish(42L, UUID.randomUUID()));
        verifyNoInteractions(kafka);
    }
}
