package com.example.starter.messaging.outbox;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

@Service
@ConditionalOnProperty(name = "outbox.enabled", havingValue = "true")
@RequiredArgsConstructor
public class TaskSnapshotEnqueuer {
    private final OutboxRepository events;
    private final Clock clock;

    /** Stores the event in the caller's transaction, so it commits or rolls back with the task change. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(long taskId, String title) {
        events.save(new OutboxEvent(taskId, title, clock.instant()));
    }
}
