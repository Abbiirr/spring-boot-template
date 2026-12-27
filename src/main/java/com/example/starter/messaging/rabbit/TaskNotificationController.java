package com.example.starter.messaging.rabbit;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/task-notifications")
@ConditionalOnProperty(name = "app.rabbit.enabled", havingValue = "true")
class TaskNotificationController {
    record Accepted(UUID eventId) {}

    private final JdbcTemplate jdbc;
    private final TaskNotificationPublisher publisher;
    private final TaskNotificationReceipt receipts;

    TaskNotificationController(JdbcTemplate jdbc, TaskNotificationPublisher publisher,
                               TaskNotificationReceipt receipts) {
        this.jdbc = jdbc;
        this.publisher = publisher;
        this.receipts = receipts;
    }

    @PostMapping("/tasks/{taskId}")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Accepted notifyTask(@PathVariable long taskId) {
        Boolean exists = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM tasks WHERE id = ?)",
                Boolean.class, taskId);
        if (!Boolean.TRUE.equals(exists)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found");
        }
        var event = new TaskNotification(UUID.randomUUID(), taskId);
        try {
            publisher.publish(event);
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Broker publication failed", e);
        }
        return new Accepted(event.eventId());
    }

    @GetMapping("/{eventId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void receipt(@PathVariable UUID eventId) {
        if (!receipts.exists(eventId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Receipt not found");
        }
    }
}
