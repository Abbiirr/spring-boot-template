package com.example.starter.messaging.kafka;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tasks")
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true")
class TaskSnapshotController {
    record PublishRequest(@NotNull UUID eventId) {}

    private final TaskSnapshotPublisher publisher;

    TaskSnapshotController(TaskSnapshotPublisher publisher) {
        this.publisher = publisher;
    }

    @PostMapping("/{id}/snapshot")
    ResponseEntity<Void> publish(@PathVariable long id, @jakarta.validation.Valid @RequestBody PublishRequest request) {
        publisher.publish(id, request.eventId());
        return ResponseEntity.accepted().build();
    }
}
