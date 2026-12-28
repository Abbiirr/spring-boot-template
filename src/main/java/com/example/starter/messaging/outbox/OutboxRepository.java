package com.example.starter.messaging.outbox;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.QueryHints;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface OutboxRepository extends JpaRepository<OutboxEvent, UUID> {
    /** The lock timeout that Hibernate renders as SKIP LOCKED or its equivalent. */
    String SKIP_LOCKED = "-2";

    /** Selects only the identifier. A locking read does not refresh an event that is already loaded. */
    interface EventId {
        UUID getEventId();
    }

    List<EventId> findByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAt(
            OutboxEvent.Status status, Instant now, Limit limit);

    List<EventId> findByStatusAndLeaseUntilLessThanEqualOrderByLeaseUntil(
            OutboxEvent.Status status, Instant now, Limit limit);

    long countByStatus(OutboxEvent.Status status);

    /** Waits for the lock. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<OutboxEvent> findWithLockByEventId(UUID eventId);

    /** Returns nothing if another dispatcher holds the event. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = SKIP_LOCKED))
    Optional<OutboxEvent> findUnlockedByEventId(UUID eventId);
}
