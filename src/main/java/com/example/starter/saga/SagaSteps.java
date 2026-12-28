package com.example.starter.saga;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/** Applies one step to a locked order. The effects and the state transition share the worker's transaction. */
@Component
@ConditionalOnProperty(name = "app.saga.enabled", havingValue = "true")
@RequiredArgsConstructor
class SagaSteps {
    private static final long UNIT_PRICE_CENTS = 100;

    private final SagaInventoryRepository inventory;
    private final SagaCreditRepository credit;
    private final SagaReservationRepository reservations;
    private final SagaLedgerRepository ledger;
    private final Clock clock;

    @Transactional(propagation = Propagation.MANDATORY)
    public void advance(SagaOrder order) {
        switch (order.step()) {
            case RESERVE -> reserve(order);
            case CHARGE -> charge(order);
            case FINISH -> order.moveTo(SagaOrder.Status.COMPLETED, SagaOrder.Step.DONE, null, clock.instant());
            case REFUND -> refund(order);
            case RELEASE -> release(order);
            case DONE -> throw new IllegalStateException("Unexpected saga step");
        }
    }

    private void reserve(SagaOrder order) {
        boolean reserved = inventory.findWithLockBySku(order.sku())
                .map(stock -> stock.reserve(order.quantity()))
                .orElse(false);
        if (!reserved) {
            order.moveTo(SagaOrder.Status.FAILED, SagaOrder.Step.DONE, "Insufficient inventory", clock.instant());
            return;
        }
        reservations.save(new SagaReservation(order));
        order.moveTo(SagaOrder.Status.PROCESSING, SagaOrder.Step.CHARGE, null, clock.instant());
    }

    private void charge(SagaOrder order) {
        long amount = order.quantity() * UNIT_PRICE_CENTS;
        boolean charged = credit.findWithLockById(SagaCredit.ACCOUNT)
                .map(account -> account.charge(amount))
                .orElse(false);
        if (!charged) {
            order.moveTo(SagaOrder.Status.CANCELLING, SagaOrder.Step.RELEASE, "Insufficient demo credit", clock.instant());
            return;
        }
        ledger.save(new SagaLedgerEntry(order.id(), SagaLedgerEntry.Type.CHARGE, amount, clock.instant()));
        order.moveTo(SagaOrder.Status.PROCESSING, SagaOrder.Step.FINISH, null, clock.instant());
    }

    private void refund(SagaOrder order) {
        long amount = ledger.findByOrderIdAndEntryType(order.id(), SagaLedgerEntry.Type.CHARGE)
                .orElseThrow(() -> new IllegalStateException("Charge missing")).amountCents();
        credit.findWithLockById(SagaCredit.ACCOUNT)
                .orElseThrow(() -> new IllegalStateException("Demo credit account missing"))
                .refund(amount);
        ledger.save(new SagaLedgerEntry(order.id(), SagaLedgerEntry.Type.REFUND, amount, clock.instant()));
        order.moveTo(SagaOrder.Status.CANCELLING, SagaOrder.Step.RELEASE, null, clock.instant());
    }

    private void release(SagaOrder order) {
        SagaReservation reservation = reservations.findById(order.id())
                .orElseThrow(() -> new IllegalStateException("Reservation missing"));
        inventory.findWithLockBySku(reservation.sku())
                .orElseThrow(() -> new IllegalStateException("Inventory missing"))
                .release(reservation.quantity());
        reservations.delete(reservation);
        String reason = order.failureReason();
        order.moveTo(reason == null ? SagaOrder.Status.CANCELLED : SagaOrder.Status.FAILED,
                SagaOrder.Step.DONE, reason, clock.instant());
    }
}
