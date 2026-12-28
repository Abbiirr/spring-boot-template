package com.example.starter.task;

import com.example.starter.messaging.outbox.TaskSnapshotEnqueuer;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

@Service
@RequiredArgsConstructor
class TaskService {
    private final TaskRepository tasks;
    /** Null unless the Redis cache is enabled. */
    @Nullable
    private final TaskCache cache;
    /** Null unless the outbox is enabled. */
    @Nullable
    private final TaskSnapshotEnqueuer outbox;

    @Transactional
    public TaskResponse create(String title) {
        TaskResponse response = tasks.save(new Task(title.strip())).response();
        if (outbox != null) outbox.enqueue(response.id(), response.title());
        return response;
    }

    @Transactional(readOnly = true)
    public TaskResponse get(long id) {
        if (cache == null) return find(id);
        Optional<TaskResponse> cached = cache.get(id);
        if (cached.isPresent()) return cached.get();
        Optional<String> generation = cache.generation(id);
        TaskResponse task = find(id);
        generation.ifPresent(token -> afterCommit(() -> cache.put(task, token)));
        return task;
    }

    @Transactional
    public TaskResponse update(long id, String title) {
        return update(id, title, null);
    }

    @Transactional
    public TaskResponse update(long id, String title, String ifMatch) {
        Task task = tasks.findById(id).orElseThrow(TaskService::notFound);
        if (ifMatch != null && !TaskEtags.matches(ifMatch, task.response().version())) {
            throw new ResponseStatusException(HttpStatus.PRECONDITION_FAILED, "Task version has changed");
        }
        task.rename(title.strip());
        try {
            tasks.flush();
        } catch (OptimisticLockingFailureException | jakarta.persistence.OptimisticLockException ex) {
            // Without the cause: Spring would otherwise select the handler for the cause, which always returns 409.
            throw new ResponseStatusException(ifMatch == null ? HttpStatus.CONFLICT : HttpStatus.PRECONDITION_FAILED,
                    "Task version has changed");
        }
        TaskResponse response = task.response();
        if (outbox != null) outbox.enqueue(response.id(), response.title());
        if (cache != null) afterCommit(() -> cache.evict(id));
        return response;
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
