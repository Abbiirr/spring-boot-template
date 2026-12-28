package com.example.starter.messaging.outbox;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "outbox.enabled", havingValue = "true")
@RequiredArgsConstructor
class OutboxDispatcher {
    /** Limits one poll, because other scheduled work can share the thread. */
    static final int BATCH = 100;
    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);
    private final OutboxStore store;
    private final SnapshotSender sender;

    /** Sends due events until none is left, the batch is full or the broker fails. */
    @Scheduled(fixedDelayString = "${outbox.poll-delay-ms:1000}",
            initialDelayString = "${outbox.initial-delay-ms:1000}")
    public void dispatch() {
        for (int i = 0; i < BATCH; i++) {
            OutboxStore.Claim claim = store.claim();
            if (claim == null || !publish(claim)) return;
        }
    }

    /** Returns false if the broker failed, since the next event would most likely fail as well. */
    private boolean publish(OutboxStore.Claim claim) {
        // Claim transaction has committed before any broker I/O.
        try {
            sender.send(claim.eventId(), claim.taskId(), claim.title());
        } catch (UndeliverableSnapshotException e) {
            log.error("Snapshot {} cannot be delivered and is now DEAD", claim.eventId(), e);
            store.undeliverable(claim);
            return true;
        } catch (RuntimeException e) {
            // One line without a stack trace, because this repeats for as long as the broker is unavailable.
            log.warn("Snapshot {} attempt {} of {} failed: {}", claim.eventId(), claim.attempts(),
                    OutboxEvent.MAX_ATTEMPTS, NestedExceptionUtils.getMostSpecificCause(e).toString());
            store.failed(claim);
            return false;
        }
        if (!store.sent(claim)) {
            log.warn("Snapshot {} lease was replaced before completion", claim.eventId());
        }
        return true;
    }
}
