package com.example.starter.messaging.rabbit;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.UUID;

@Service
@RequiredArgsConstructor
class TaskNotificationReceipt {
    private final NotificationReceiptRepository receipts;
    private final Clock clock;

    public void record(TaskNotification event) {
        if (event == null || event.eventId() == null || event.taskId() == null || event.taskId() <= 0) {
            throw new IllegalArgumentException("Invalid notification");
        }
        try {
            // The insert commits in its own transaction. The primary key decides which delivery is first.
            receipts.saveAndFlush(new NotificationReceipt(event, clock.instant()));
        } catch (DataIntegrityViolationException duplicate) {
            TaskNotification recorded = receipts.findById(event.eventId()).orElseThrow(() -> duplicate).event();
            if (!recorded.equals(event)) {
                throw new IllegalArgumentException("Event ID reused with different contents");
            }
        }
    }

    boolean exists(UUID eventId) {
        return receipts.existsById(eventId);
    }
}
