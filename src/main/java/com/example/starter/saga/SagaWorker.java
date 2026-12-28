package com.example.starter.saga;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

@Service
@ConditionalOnProperty(name = "app.saga.enabled", havingValue = "true")
public class SagaWorker {
    private static final Logger log = LoggerFactory.getLogger(SagaWorker.class);
    // A worker that finds an order locked or already advanced tries the next candidate.
    private static final Limit CANDIDATES = Limit.of(10);

    private final SagaOrderRepository orders;
    private final SagaSteps steps;
    private final Clock clock;
    private final TransactionTemplate transaction;

    /** The state a worker saw under lock before it attempted a step. */
    private record Attempt(SagaOrder.Step step, int attempts) {
        boolean isCurrentFor(SagaOrder order) {
            return order.step() == step && order.attempts() == attempts;
        }
    }

    SagaWorker(SagaOrderRepository orders, SagaSteps steps, Clock clock, PlatformTransactionManager manager) {
        this.orders = orders;
        this.steps = steps;
        this.clock = clock;
        this.transaction = new TransactionTemplate(manager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Process at most one due step. */
    public void tick() {
        for (UUID id : orders.findDue(clock.instant(), CANDIDATES)) {
            if (process(id)) return;
        }
    }

    private boolean process(UUID id) {
        AtomicReference<Attempt> attempt = new AtomicReference<>();
        try {
            return Boolean.TRUE.equals(transaction.execute(status -> {
                Optional<SagaOrder> order = orders.lockDue(id, clock.instant());
                if (order.isEmpty()) return false;
                attempt.set(new Attempt(order.get().step(), order.get().attempts()));
                steps.advance(order.get());
                return true;
            }));
        } catch (RuntimeException failure) {
            if (attempt.get() == null) throw failure;
            log.warn("Saga order {} failed at step {}", id, attempt.get().step(), failure);
            recordFailure(id, attempt.get());
            return true;
        }
    }

    /**
     * The failed step has rolled back completely, including its lock. Another worker or a cancellation may
     * have moved the order since, so the failure counts only if the order is still where the attempt left it.
     */
    private void recordFailure(UUID id, Attempt attempt) {
        transaction.executeWithoutResult(status -> orders.findWithLockById(id)
                .filter(attempt::isCurrentFor)
                .ifPresent(order -> order.recordFailure(clock.instant())));
    }
}
