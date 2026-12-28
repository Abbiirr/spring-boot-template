package com.example.starter.messaging.kafka;

import com.example.starter.task.TaskLookup;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class TaskSnapshotPublisherTest {
    @Test
    @SuppressWarnings("unchecked")
    void missingTaskIsNotPublished() {
        TaskLookup tasks = mock(TaskLookup.class);
        KafkaTemplate<Object, Object> kafka = (KafkaTemplate<Object, Object>) mock(KafkaTemplate.class);
        when(tasks.findTitle(42)).thenReturn(Optional.empty());
        TaskSnapshotPublisher publisher = new TaskSnapshotPublisher(tasks, kafka, new ObjectMapper());
        assertThrows(ResponseStatusException.class, () -> publisher.publish(42L, UUID.randomUUID()));
        verifyNoInteractions(kafka);
    }
}
