package com.example.starter.messaging.kafka;

import com.example.starter.task.TaskLookup;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Service
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true")
@RequiredArgsConstructor
class TaskSnapshotPublisher {
    private final TaskLookup tasks;
    private final KafkaTemplate<Object, Object> kafka;
    private final ObjectMapper json;

    void publish(long taskId, UUID eventId) {
        String title = tasks.findTitle(taskId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));
        try {
            String payload = json.writeValueAsString(new TaskSnapshotEvent(eventId, taskId, title));
            kafka.send("task-snapshots", Long.toString(taskId), payload).get(15, TimeUnit.SECONDS);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize task snapshot", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Publication interrupted", e);
        } catch (ExecutionException | TimeoutException | KafkaException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Publication not confirmed", e);
        }
    }
}
