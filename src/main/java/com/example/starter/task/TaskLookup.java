package com.example.starter.task;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

import java.util.Optional;

/** Read access to tasks for other features. The entity and its repository stay internal to this package. */
@Service
@RequiredArgsConstructor
public class TaskLookup {
    private final TaskRepository tasks;

    public boolean exists(long id) {
        return tasks.existsById(id);
    }

    public Optional<String> findTitle(long id) {
        return tasks.findById(id).map(task -> task.response().title());
    }

    /** Counts the newest tasks up to the limit, without scanning the whole table. */
    public int countNewest(int limit) {
        return tasks.findAllByOrderByIdDesc(Limit.of(limit)).size();
    }
}
