package com.example.starter.messaging.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.Clock;

@Component
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true")
@RequiredArgsConstructor
class TaskSnapshotConsumer {
    private final ObjectMapper json;
    private final SnapshotAuditRepository audits;
    private final Clock clock;

    @KafkaListener(topics = "task-snapshots", groupId = "task-snapshot-audit")
    public void consume(String payload) {
        TaskSnapshotEvent event;
        try {
            event = json.readValue(payload, TaskSnapshotEvent.class);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid snapshot JSON", e);
        }
        if (event == null || event.eventId() == null || event.taskId() <= 0
                || event.title() == null || event.title().isBlank() || event.title().length() > 120) {
            throw new IllegalArgumentException("Invalid snapshot fields");
        }
        try {
            // The insert commits in its own transaction. The primary key decides which delivery is first.
            audits.saveAndFlush(new SnapshotAudit(event, clock.instant()));
        } catch (DataIntegrityViolationException duplicate) {
            TaskSnapshotEvent recorded = audits.findById(event.eventId()).orElseThrow(() -> duplicate).event();
            if (!recorded.equals(event)) {
                throw new IllegalArgumentException("Event ID reused with different contents");
            }
        }
    }
}
