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
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "saga_orders")
class SagaOrder {
    enum Status { PROCESSING, COMPLETED, CANCELLING, CANCELLED, FAILED, MANUAL_REVIEW }

    enum Step { RESERVE, CHARGE, FINISH, REFUND, RELEASE, DONE }

    static final int MAX_ATTEMPTS = 3;

    /** The states in which a worker still has a step to do. */
    static final Set<Status> ACTIVE = Set.of(Status.PROCESSING, Status.CANCELLING);

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true)
    private UUID requestId;

    @Column(nullable = false, length = 120)
    private String sku;

    @Column(nullable = false)
    private int quantity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private Status status = Status.PROCESSING;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Step step = Step.RESERVE;

    @Column(nullable = false)
    private int attempts;

    @Column(length = 240)
    private String lastError;

    @Column(length = 240)
    private String failureReason;

    @Column(nullable = false)
    private Instant nextAttemptAt;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    protected SagaOrder() {}

    SagaOrder(CreateOrder request, Instant now) {
        this.requestId = request.requestId();
        this.sku = request.sku();
        this.quantity = request.quantity();
        this.nextAttemptAt = now;
        this.createdAt = now;
        this.updatedAt = now;
    }

    UUID id() { return id; }

    String sku() { return sku; }

    int quantity() { return quantity; }

    Status status() { return status; }

    Step step() { return step; }

    int attempts() { return attempts; }

    String failureReason() { return failureReason; }

    boolean isDue(Instant now) {
        return ACTIVE.contains(status) && !nextAttemptAt.isAfter(now);
    }

    boolean matches(CreateOrder request) {
        return sku.equals(request.sku()) && quantity == request.quantity();
    }

    /** Records a successful step. The reason explains a compensation or failure and is otherwise null. */
    void moveTo(Status status, Step step, String reason, Instant now) {
        this.status = status;
        this.step = step;
        this.attempts = 0;
        this.lastError = reason;
        this.failureReason = reason;
        this.nextAttemptAt = now;
        this.updatedAt = now;
    }

    void recordFailure(Instant now) {
        attempts++;
        if (attempts >= MAX_ATTEMPTS) status = Status.MANUAL_REVIEW;
        lastError = "Step " + step + " failed";
        nextAttemptAt = now.plusSeconds(1L << (attempts - 1));
        updatedAt = now;
    }

    OrderView view() {
        return new OrderView(id, requestId, sku, quantity, status.name(), step.name(), attempts, lastError);
    }
}
