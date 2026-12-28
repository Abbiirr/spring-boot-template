package com.example.starter.messaging.outbox;

import java.util.UUID;

interface SnapshotSender {
    /**
     * Returns once the broker has confirmed the event. Throws UndeliverableSnapshotException if a retry
     * cannot succeed. Any other exception means that a later attempt can succeed.
     */
    void send(UUID eventId, long taskId, String title);
}
