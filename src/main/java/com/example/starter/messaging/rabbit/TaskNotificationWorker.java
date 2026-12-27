package com.example.starter.messaging.rabbit;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
@ConditionalOnProperty(name = "app.rabbit.enabled", havingValue = "true")
class TaskNotificationWorker {
    private final ObjectMapper mapper;
    private final TaskNotificationReceipt receipts;

    TaskNotificationWorker(ObjectMapper mapper, TaskNotificationReceipt receipts) {
        this.mapper = mapper;
        this.receipts = receipts;
    }

    @RabbitListener(queues = RabbitConfiguration.QUEUE)
    public void receive(Message message) {
        try {
            var event = mapper.readValue(message.getBody(), TaskNotification.class);
            receipts.record(event);
        } catch (IOException | RuntimeException e) {
            // A failed transaction must never be acknowledged as successful.
            // Rejected deliveries are routed to the configured dead-letter queue.
            throw new AmqpRejectAndDontRequeueException("Notification processing failed", e);
        }
    }
}
