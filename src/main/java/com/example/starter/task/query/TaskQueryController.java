package com.example.starter.task.query;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequiredArgsConstructor
class TaskQueryController {
    private final TaskQueryRepository repository;

    record TaskPage(List<TaskRow> items, Long nextAfter) {}

    @GetMapping("/api/v1/tasks")
    TaskPage list(@RequestParam(defaultValue = "25") int limit,
                  @RequestParam(defaultValue = "0") long after,
                  @RequestParam(required = false) String title) {
        if (limit < 1 || limit > 100 || after < 0 || (title != null && (title.length() > 120 || title.indexOf(0) >= 0))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid pagination or title filter");
        }
        String filter = title == null || title.isBlank() ? null : title.strip();
        List<TaskRow> rows = repository.find(after, filter, limit + 1);
        boolean hasMore = rows.size() > limit;
        List<TaskRow> items = hasMore ? List.copyOf(rows.subList(0, limit)) : rows;
        return new TaskPage(items, hasMore ? items.get(items.size() - 1).id() : null);
    }
}
