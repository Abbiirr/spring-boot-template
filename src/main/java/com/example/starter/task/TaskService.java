package com.example.starter.task;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

@Service
class TaskService {
    private final TaskRepository tasks;
    private final TaskCache cache;

    TaskService(TaskRepository tasks, ObjectProvider<TaskCache> cache) {
        this.tasks = tasks;
        this.cache = cache.getIfAvailable();
    }

    @Transactional
    public TaskResponse create(String title) {
        return tasks.save(new Task(title.strip())).response();
    }

    @Transactional(readOnly = true)
    public TaskResponse get(long id) {
        if (cache == null) return find(id);
        var cached = cache.get(id);
        if (cached.isPresent()) return cached.get();
        var generation = cache.generation(id);
        var task = find(id);
        generation.ifPresent(token -> afterCommit(() -> cache.put(task, token)));
        return task;
    }

    @Transactional
    public TaskResponse update(long id, String title) {
        var task = tasks.findById(id).orElseThrow(TaskService::notFound);
        task.rename(title.strip());
        if (cache != null) afterCommit(() -> cache.evict(id));
        return task.response();
    }

    private TaskResponse find(long id) {
        return tasks.findById(id).map(Task::response).orElseThrow(TaskService::notFound);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found");
    }

    private static void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Task cache operations require a transaction");
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }
}
