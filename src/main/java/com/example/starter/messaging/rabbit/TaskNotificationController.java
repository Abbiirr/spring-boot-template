package com.example.starter.messaging.rabbit;

import com.example.starter.task.TaskLookup;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/task-notifications")
@ConditionalOnProperty(name = "app.rabbit.enabled", havingValue = "true")
@RequiredArgsConstructor
class TaskNotificationController {
    record Accepted(UUID eventId) {}

    private final TaskLookup tasks;
    private final TaskNotificationPublisher publisher;
    private final TaskNotificationReceipt receipts;

    @PostMapping("/tasks/{taskId}")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Accepted notifyTask(@PathVariable long taskId) {
        if (!tasks.exists(taskId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found");
        }
        TaskNotification event = new TaskNotification(UUID.randomUUID(), taskId);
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
