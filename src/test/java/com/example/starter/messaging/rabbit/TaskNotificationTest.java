package com.example.starter.messaging.rabbit;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.dao.DataIntegrityViolationException;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TaskNotificationTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void publisherWaitsForBrokerConfirmation() {
        RabbitTemplate rabbit = mock(RabbitTemplate.class);
        doAnswer(call -> {
            CorrelationData correlation = call.getArgument(3);
            correlation.getFuture().complete(new CorrelationData.Confirm(true, null));
            return null;
        }).when(rabbit).send(eq(RabbitConfiguration.EXCHANGE), eq(RabbitConfiguration.ROUTING),
                any(Message.class), any(CorrelationData.class));
        new TaskNotificationPublisher(rabbit, mapper).publish(new TaskNotification(UUID.randomUUID(), 1L));
        verify(rabbit).send(eq(RabbitConfiguration.EXCHANGE), eq(RabbitConfiguration.ROUTING),
                any(Message.class), any(CorrelationData.class));
    }

    @Test
    void publisherReportsBrokerRejection() {
        RabbitTemplate rabbit = mock(RabbitTemplate.class);
        doAnswer(call -> {
            CorrelationData correlation = call.getArgument(3);
            correlation.getFuture().complete(new CorrelationData.Confirm(false, "rejected"));
            return null;
        }).when(rabbit).send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));
        assertThatThrownBy(() -> new TaskNotificationPublisher(rabbit, mapper)
                .publish(new TaskNotification(UUID.randomUUID(), 1L)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void workerRecordsValidEventAndRejectsMalformedPayload() throws Exception {
        TaskNotificationReceipt receipts = mock(TaskNotificationReceipt.class);
        TaskNotificationWorker worker = new TaskNotificationWorker(mapper, receipts);
        TaskNotification event = new TaskNotification(UUID.randomUUID(), 42L);
        worker.receive(new Message(mapper.writeValueAsBytes(event), new MessageProperties()));
        verify(receipts).record(event);
        Message malformed = new Message("{".getBytes(StandardCharsets.UTF_8), new MessageProperties());
        assertThatThrownBy(() -> worker.receive(malformed))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
    }

    @Test
    void receiptInsertsWithoutReadingAndRejectsInvalidEvents() {
        NotificationReceiptRepository stored = mock(NotificationReceiptRepository.class);
        TaskNotificationReceipt receipts = new TaskNotificationReceipt(stored, Clock.systemUTC());
        TaskNotification event = new TaskNotification(UUID.randomUUID(), 42L);
        receipts.record(event);
        verify(stored).saveAndFlush(argThat(receipt -> receipt.event().equals(event)));
        verifyNoMoreInteractions(stored);
        assertThatThrownBy(() -> receipts.record(new TaskNotification(null, 42L)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void acceptsMatchingRedeliveryAndRejectsConflictingReuse() {
        NotificationReceiptRepository stored = mock(NotificationReceiptRepository.class);
        TaskNotificationReceipt receipts = new TaskNotificationReceipt(stored, Clock.systemUTC());
        TaskNotification event = new TaskNotification(UUID.randomUUID(), 42L);
        when(stored.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate"));
        when(stored.findById(event.eventId())).thenReturn(Optional.of(new NotificationReceipt(event, Instant.now())));
        receipts.record(event);
        assertThatThrownBy(() -> receipts.record(new TaskNotification(event.eventId(), 43L)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("different contents");
    }
}
