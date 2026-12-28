package com.example.starter.messaging.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaProducerException;
import org.springframework.kafka.core.KafkaTemplate;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KafkaSnapshotSenderTest {
    private static final UUID ID = UUID.fromString("4d8960ec-7358-46a0-86df-746b1ab85922");
    @SuppressWarnings("unchecked")
    private final KafkaTemplate<Object, Object> kafka = mock(KafkaTemplate.class);
    private final KafkaSnapshotSender sender = new KafkaSnapshotSender(kafka, new ObjectMapper());

    private void brokerAnswers(Exception failure) {
        when(kafka.send(anyString(), any(), any())).thenReturn(
                failure == null ? CompletableFuture.completedFuture(null) : CompletableFuture.failedFuture(failure));
    }

    @Test
    void sendsJsonWithTheTaskAsKey() {
        brokerAnswers(null);
        sender.send(ID, 42, "Title");
        verify(kafka).send("task-snapshots", "42", "{\"eventId\":\"" + ID + "\",\"taskId\":42,\"title\":\"Title\"}");
    }

    @Test
    void brokerFailureCanBeRetried() {
        brokerAnswers(new KafkaProducerException(null, "Failed to send", new TimeoutException("no broker")));
        assertThatThrownBy(() -> sender.send(ID, 42, "Title")).isExactlyInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectionWithoutAFutureCanBeRetried() {
        when(kafka.send(anyString(), any(), any()))
                .thenThrow(new KafkaException("Send failed", new TimeoutException("no metadata")));
        assertThatThrownBy(() -> sender.send(ID, 42, "Title")).isExactlyInstanceOf(IllegalStateException.class);
    }

    @Test
    void oversizedEventIsUndeliverable() {
        brokerAnswers(new KafkaProducerException(null, "Failed to send", new RecordTooLargeException("too large")));
        assertThatThrownBy(() -> sender.send(ID, 42, "Title")).isInstanceOf(UndeliverableSnapshotException.class);
    }
}
