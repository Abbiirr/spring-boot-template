package com.example.starter.messaging.outbox;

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

@Entity
@Table(name = "task_snapshot_outbox")
class OutboxEvent {
    enum Status { PENDING, SENDING, SENT, DEAD }

    /** With the longest delay of one minute, an event survives a broker outage of about a day. */
    static final int MAX_ATTEMPTS = 1440;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID eventId;

    @Column(nullable = false)
    private long taskId;

    @Column(nullable = false, length = 120)
    private String title;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status = Status.PENDING;

    @Column(nullable = false)
    private int attempts;

    @Column(nullable = false)
    private Instant nextAttemptAt;

    private UUID claimToken;

    private Instant leaseUntil;

    @Column(nullable = false)
    private Instant createdAt;

    private Instant sentAt;

    protected OutboxEvent() {}

    OutboxEvent(long taskId, String title, Instant now) {
        this.taskId = taskId;
        this.title = title;
        this.nextAttemptAt = now;
        this.createdAt = now;
    }

    UUID eventId() { return eventId; }

    long taskId() { return taskId; }

    String title() { return title; }

    Status status() { return status; }

    int attempts() { return attempts; }

    Instant nextAttemptAt() { return nextAttemptAt; }

    UUID claimToken() { return claimToken; }

    Instant leaseUntil() { return leaseUntil; }

    Instant sentAt() { return sentAt; }

    /** True if the event waits for an attempt, or if the dispatcher that claimed it let its lease expire. */
    boolean isDue(Instant now) {
        return switch (status) {
            case PENDING -> !nextAttemptAt.isAfter(now);
            case SENDING -> !leaseUntil.isAfter(now);
            case SENT, DEAD -> false;
        };
    }

    boolean isClaimedBy(UUID token) {
        return status == Status.SENDING && token.equals(claimToken);
    }

    /** Starts an attempt. Returns false if a crash used up the final attempt, which ends the event. */
    boolean claim(UUID token, Instant leaseUntil) {
        if (status == Status.SENDING && attempts >= MAX_ATTEMPTS) {
            release(Status.DEAD);
            return false;
        }
        this.status = Status.SENDING;
        this.attempts++;
        this.claimToken = token;
        this.leaseUntil = leaseUntil;
        return true;
    }

    void markSent(Instant now) {
        release(Status.SENT);
        sentAt = now;
    }

    /** Schedules the next attempt with a growing delay, or ends the event after the final attempt. */
    void markFailed(Instant now) {
        release(attempts >= MAX_ATTEMPTS ? Status.DEAD : Status.PENDING);
        nextAttemptAt = now.plusSeconds(Math.min(60, 1 << Math.min(attempts, 6)));
    }

    /** Ends the event at once, because no retry can succeed. */
    void markUndeliverable() {
        release(Status.DEAD);
    }

    private void release(Status next) {
        status = next;
        claimToken = null;
        leaseUntil = null;
    }
}
