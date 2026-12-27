package com.example.starter.messaging.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true")
class TaskSnapshotConsumer {
    private final ObjectMapper json;
    private final JdbcTemplate jdbc;

    TaskSnapshotConsumer(ObjectMapper json, JdbcTemplate jdbc) {
        this.json = json;
        this.jdbc = jdbc;
    }

    @Transactional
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
        int inserted = jdbc.update("""
                INSERT INTO task_snapshot_audit (event_id, task_id, title)
                VALUES (?, ?, ?) ON CONFLICT (event_id) DO NOTHING
                """, event.eventId(), event.taskId(), event.title());
        if (inserted == 0) {
            Integer matches = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM task_snapshot_audit
                    WHERE event_id = ? AND task_id = ? AND title = ?
                    """, Integer.class, event.eventId(), event.taskId(), event.title());
            if (matches == null || matches != 1) {
                throw new IllegalArgumentException("Event ID reused with different contents");
            }
        }
    }
}
