package com.example.starter.saga;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** A unique constraint on order and type prevents a second charge or refund for the same order. */
@Entity
@Table(name = "saga_ledger")
class SagaLedgerEntry {
    enum Type { CHARGE, REFUND }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID orderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 8)
    private Type entryType;

    @Column(nullable = false)
    private long amountCents;

    @Column(nullable = false)
    private Instant createdAt;

    protected SagaLedgerEntry() {}

    SagaLedgerEntry(UUID orderId, Type entryType, long amountCents, Instant now) {
        this.orderId = orderId;
        this.entryType = entryType;
        this.amountCents = amountCents;
        this.createdAt = now;
    }

    long amountCents() { return amountCents; }
}
