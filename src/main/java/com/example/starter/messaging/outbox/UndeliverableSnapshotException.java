package com.example.starter.messaging.outbox;

/** The event itself is the problem, not the broker, so sending it again unchanged cannot succeed. */
class UndeliverableSnapshotException extends RuntimeException {
    UndeliverableSnapshotException(Throwable cause) {
        super("Snapshot cannot be delivered", cause);
    }
}
