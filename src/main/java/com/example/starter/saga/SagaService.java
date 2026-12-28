package com.example.starter.saga;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

@Service
@ConditionalOnProperty(name = "app.saga.enabled", havingValue = "true")
@RequiredArgsConstructor
public class SagaService {
    private final SagaOrderRepository orders;
    private final SagaLedgerRepository ledger;
    private final SagaReservationRepository reservations;
    private final Clock clock;

    public OrderView create(CreateOrder request) {
        SagaOrder order;
        try {
            // The insert commits in its own transaction. The unique request ID decides which call creates the order.
            order = orders.saveAndFlush(new SagaOrder(request, clock.instant()));
        } catch (DataIntegrityViolationException duplicate) {
            order = orders.findByRequestId(request.requestId()).orElseThrow(() -> duplicate);
        }
        if (!order.matches(request)) {
            throw new SagaException(HttpStatus.CONFLICT, "Request ID already used with different order details");
        }
        return order.view();
    }

    public OrderView get(UUID id) {
        return orders.findById(id).orElseThrow(SagaService::notFound).view();
    }

    @Transactional
    public OrderView cancel(UUID id) {
        SagaOrder order = orders.findWithLockById(id).orElseThrow(SagaService::notFound);
        switch (order.status()) {
            case CANCELLED, CANCELLING, FAILED -> { }
            case MANUAL_REVIEW -> throw new SagaException(HttpStatus.CONFLICT, "Order requires manual review");
            case PROCESSING, COMPLETED -> compensate(order);
        }
        return order.view();
    }

    private void compensate(SagaOrder order) {
        SagaOrder.Step step = ledger.existsByOrderIdAndEntryType(order.id(), SagaLedgerEntry.Type.CHARGE) ? SagaOrder.Step.REFUND
                : reservations.existsById(order.id()) ? SagaOrder.Step.RELEASE
                : SagaOrder.Step.DONE;
        SagaOrder.Status status = step == SagaOrder.Step.DONE ? SagaOrder.Status.CANCELLED : SagaOrder.Status.CANCELLING;
        order.moveTo(status, step, null, clock.instant());
    }

    private static SagaException notFound() {
        return new SagaException(HttpStatus.NOT_FOUND, "Order not found");
    }
}
