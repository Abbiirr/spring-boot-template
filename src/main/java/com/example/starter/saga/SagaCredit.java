package com.example.starter.saga;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** The single demonstration account. */
@Entity
@Table(name = "saga_credit")
class SagaCredit {
    static final int ACCOUNT = 1;

    @Id
    private Integer id;

    @Column(nullable = false)
    private long balanceCents;

    protected SagaCredit() {}

    SagaCredit(long balanceCents) {
        this.id = ACCOUNT;
        this.balanceCents = balanceCents;
    }

    long balanceCents() { return balanceCents; }

    /** Returns false and changes nothing if the balance is too low. */
    boolean charge(long amountCents) {
        if (balanceCents < amountCents) return false;
        balanceCents -= amountCents;
        return true;
    }

    void refund(long amountCents) {
        balanceCents += amountCents;
    }
}
