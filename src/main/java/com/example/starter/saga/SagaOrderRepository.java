package com.example.starter.saga;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.QueryHints;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface SagaOrderRepository extends JpaRepository<SagaOrder, UUID> {
    /** The lock timeout that Hibernate renders as SKIP LOCKED or its equivalent. */
    String SKIP_LOCKED = "-2";

    /** Selects only the identifier. A locking read does not refresh an order that is already loaded. */
    interface OrderId {
        UUID getId();
    }

    Optional<SagaOrder> findByRequestId(UUID requestId);

    List<OrderId> findByStatusInAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAscCreatedAtAsc(
            Collection<SagaOrder.Status> statuses, Instant now, Limit limit);

    /** Waits for the lock. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<SagaOrder> findWithLockById(UUID id);

    /**
     * Returns nothing if another worker holds the order. Skipping it avoids waiting and is not needed
     * for correctness: a dialect without SKIP LOCKED waits, then reads the committed row.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = SKIP_LOCKED))
    Optional<SagaOrder> findUnlockedById(UUID id);

    default List<UUID> findDue(Instant now, Limit limit) {
        return findByStatusInAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAscCreatedAtAsc(
                SagaOrder.ACTIVE, now, limit).stream().map(OrderId::getId).toList();
    }

    /** Locks an order only if it is still due. */
    default Optional<SagaOrder> lockDue(UUID id, Instant now) {
        return findUnlockedById(id).filter(order -> order.isDue(now));
    }
}
