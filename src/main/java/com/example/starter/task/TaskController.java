package com.example.starter.task;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;

@RestController
@RequestMapping("/api/v1/tasks")
class TaskController {
    record CreateTask(@NotBlank @Size(max = 120) String title) {}

    private final TaskService service;

    TaskController(TaskService service) {
        this.service = service;
    }

    @PostMapping
    ResponseEntity<TaskResponse> create(@Valid @RequestBody CreateTask request) {
        var task = service.create(request.title());
        return ResponseEntity.created(URI.create("/api/v1/tasks/" + task.id())).body(task);
    }

    @PutMapping("/{id}")
    TaskResponse update(@PathVariable("id") long id, @Valid @RequestBody CreateTask request) {
        return service.update(id, request.title());
    }

    @GetMapping("/{id}")
    TaskResponse get(@PathVariable("id") long id) {
        return service.get(id);
    }
}
