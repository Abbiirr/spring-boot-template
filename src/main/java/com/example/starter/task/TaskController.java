package com.example.starter.task;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;

@RestController
@RequestMapping("/api/v1/tasks")
@RequiredArgsConstructor
class TaskController {
    /** The pattern requires a character that strip() keeps, and rejects U+0000, which PostgreSQL cannot store. */
    record CreateTask(@NotBlank @Size(max = 120)
                      @Pattern(regexp = "(?s)[^\\x00]*[^\\x00\\p{javaWhitespace}][^\\x00]*", message = "must contain visible text")
                      String title) {}

    private final TaskService service;

    @PostMapping
    ResponseEntity<TaskResponse> create(@Valid @RequestBody CreateTask request) {
        TaskResponse task = service.create(request.title());
        return ResponseEntity.created(URI.create("/api/v1/tasks/" + task.id()))
                .eTag(TaskEtags.of(task.version())).body(task);
    }

    @PutMapping("/{id}")
    ResponseEntity<TaskResponse> update(@PathVariable("id") long id,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody CreateTask request) {
        TaskResponse task = service.update(id, request.title(), ifMatch);
        return ResponseEntity.ok().eTag(TaskEtags.of(task.version())).body(task);
    }

    @GetMapping("/{id}")
    ResponseEntity<TaskResponse> get(@PathVariable("id") long id) {
        TaskResponse task = service.get(id);
        return ResponseEntity.ok().eTag(TaskEtags.of(task.version())).body(task);
    }
}
