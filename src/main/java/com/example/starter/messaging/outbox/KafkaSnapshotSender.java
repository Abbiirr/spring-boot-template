package com.example.starter.messaging.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component
@ConditionalOnProperty(name = {"outbox.enabled", "app.kafka.enabled"}, havingValue = "true")
@RequiredArgsConstructor
class KafkaSnapshotSender implements SnapshotSender {
    private final KafkaTemplate<Object, Object> kafka;
    private final ObjectMapper json;

    record Snapshot(UUID eventId, long taskId, String title) {}

    @Override
    public void send(UUID eventId, long taskId, String title) {
        String payload = serialize(new Snapshot(eventId, taskId, title));
        try {
            kafka.send("task-snapshots", Long.toString(taskId), payload).get(15, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Snapshot publication interrupted", e);
        } catch (ExecutionException | TimeoutException | KafkaException e) {
            throw failure(e);
        }
    }

    private String serialize(Snapshot snapshot) {
        try {
            return json.writeValueAsString(snapshot);
        } catch (JsonProcessingException e) {
            throw new UndeliverableSnapshotException(e);
        }
    }

    /** Unknown errors count as temporary, because a wrong retry is harmless and a wrong DEAD needs an operator. */
    private static RuntimeException failure(Exception e) {
        if (NestedExceptionUtils.getMostSpecificCause(e) instanceof RecordTooLargeException) {
            return new UndeliverableSnapshotException(e);
        }
        return new IllegalStateException("Snapshot publication not confirmed", e);
    }
}
