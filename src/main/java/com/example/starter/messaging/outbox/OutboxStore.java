package com.example.starter.messaging.outbox;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Claims, completes and reschedules events. Each method locks the event, changes it and commits, so no lock
 * is held during broker I/O. Callers must not hold a transaction while publishing.
 */
@Component
@ConditionalOnProperty(name = "outbox.enabled", havingValue = "true")
@Transactional(propagation = Propagation.REQUIRES_NEW)
@RequiredArgsConstructor
class OutboxStore {
    static final Duration LEASE = Duration.ofSeconds(60);
    // A dispatcher that loses the race for one event tries the next candidate.
    private static final Limit CANDIDATES = Limit.of(10);

    private final OutboxRepository events;
    private final Clock clock;

    record Claim(UUID eventId, long taskId, String title, UUID token, int attempts) {}

    /** Returns null if no event is due. */
    public Claim claim() {
        Instant now = clock.instant();
        Claim recovered = claimFirst(events.findByStatusAndLeaseUntilLessThanEqualOrderByLeaseUntil(
                OutboxEvent.Status.SENDING, now, CANDIDATES), now);
        return recovered != null ? recovered : claimFirst(
                events.findByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAt(
                        OutboxEvent.Status.PENDING, now, CANDIDATES), now);
    }

    public boolean sent(Claim claim) {
        return changeIfOwned(claim, event -> event.markSent(clock.instant()));
    }

    public boolean failed(Claim claim) {
        return changeIfOwned(claim, event -> event.markFailed(clock.instant()));
    }

    public boolean undeliverable(Claim claim) {
        return changeIfOwned(claim, OutboxEvent::markUndeliverable);
    }

    private Claim claimFirst(List<OutboxRepository.EventId> candidates, Instant now) {
        for (OutboxRepository.EventId candidate : candidates) {
            // Another dispatcher may have taken the event since the search, so check it again under the lock.
            Optional<OutboxEvent> due = events.findUnlockedByEventId(candidate.getEventId())
                    .filter(event -> event.isDue(now));
            if (due.isPresent() && due.get().claim(UUID.randomUUID(), now.plus(LEASE))) return toClaim(due.get());
        }
        return null;
    }

    /** A dispatcher whose lease was replaced no longer owns the event and must not change it. */
    private boolean changeIfOwned(Claim claim, Consumer<OutboxEvent> change) {
        Optional<OutboxEvent> owned = events.findWithLockByEventId(claim.eventId())
                .filter(event -> event.isClaimedBy(claim.token()));
        owned.ifPresent(change);
        return owned.isPresent();
    }

    private static Claim toClaim(OutboxEvent event) {
        return new Claim(event.eventId(), event.taskId(), event.title(), event.claimToken(), event.attempts());
    }
}
